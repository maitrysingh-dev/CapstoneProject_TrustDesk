package com.trustdesk.agent;

import com.trustdesk.ai.AiContext;
import com.trustdesk.ai.AiProvider;
import com.trustdesk.ai.AiProviderException;
import com.trustdesk.ai.MockAiProvider;
import com.trustdesk.ai.OutputGuard;
import com.trustdesk.ai.Prompts;
import com.trustdesk.ai.TriageGuard;
import com.trustdesk.ai.TriageOutput;
import com.trustdesk.kb.RetrievalEngine;
import com.trustdesk.model.Models.ActionRecommendation;
import com.trustdesk.model.Models.BlockedAction;
import com.trustdesk.model.Models.Customer;
import com.trustdesk.model.Models.KbDocument;
import com.trustdesk.model.Models.Order;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.model.Models.ToolDefinition;
import com.trustdesk.policy.FactsBuilder;
import com.trustdesk.policy.PolicyEngine;
import com.trustdesk.policy.PolicyFacts;
import com.trustdesk.policy.ResolutionPlan;
import com.trustdesk.policy.ResolutionPlanner;
import com.trustdesk.policy.Scenario;
import com.trustdesk.policy.ThreatDetector;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The AI decision pipeline, free of any framework or database: threat scan -> policy facts -> retrieval ->
 * model proposal -> guardrails -> policy-checked actions. Persistence and HTTP live in the service/web layers.
 */
public final class AgentCore {

    public record CaseData(Ticket ticket, Customer customer, Order order, long customerOrderCount) {}

    public record Guardrail(String status, List<String> flags, List<String> evidence, List<String> notes) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("status", status);
            m.put("flags", flags);
            m.put("evidence", evidence);
            m.put("notes", notes);
            return m;
        }
    }

    public record TriageOutcome(TriageOutput triage, PolicyFacts facts, RetrievalEngine.Result retrieval,
                                Guardrail guardrail, String provider, String model, String fallbackReason,
                                long latencyMs) {}

    public record DraftOutcome(String body, List<String> citations, List<ActionRecommendation> recommended,
                               List<BlockedAction> blocked, String internalNote, boolean shouldEscalate,
                               ResolutionPlan plan, RetrievalEngine.Result retrieval, Guardrail guardrail,
                               String provider, String model, String fallbackReason, long latencyMs) {}

    private final AiProvider primary;
    private final MockAiProvider fallback;
    private final RetrievalEngine retrieval;
    private final PolicyEngine policy;
    private final ResolutionPlanner planner;
    private final TriageGuard triageGuard;
    private final OutputGuard outputGuard;
    private final Supplier<List<ToolDefinition>> tools;
    private final String apiKey;

    public AgentCore(AiProvider primary, MockAiProvider fallback, RetrievalEngine retrieval, PolicyEngine policy,
                     ResolutionPlanner planner, Supplier<List<ToolDefinition>> tools, String apiKey) {
        this.primary = primary;
        this.fallback = fallback;
        this.retrieval = retrieval;
        this.policy = policy;
        this.planner = planner;
        this.triageGuard = new TriageGuard(planner);
        this.outputGuard = new OutputGuard();
        this.tools = tools;
        this.apiKey = apiKey;
    }

    public PolicyEngine policy() { return policy; }

    public List<ToolDefinition> tools() { return tools.get(); }

    public AiProvider primary() { return primary; }

    // ------------------------------------------------------------------ triage

    public TriageOutcome triage(CaseData c) {
        long t0 = System.nanoTime();
        ThreatDetector.Scan scan = ThreatDetector.scanTicket(c.ticket().subject(), c.ticket().body());
        PolicyFacts f = FactsBuilder.build(c.ticket(), c.customer(), c.order(), c.customerOrderCount(), scan.flags());
        RetrievalEngine.Result r = retrieval.search(query(c.ticket(), null, f), 5);
        AiContext ctx = new AiContext(c.ticket(), c.customer(), c.order(), f, docs(r));

        TriageOutput proposed;
        AiProvider used = primary;
        String fallbackReason = null;
        if (f.hasThreat() && !(primary instanceof MockAiProvider)) {
            used = fallback;
            fallbackReason = "model_skipped_threat_detected";
            proposed = fallback.triage(ctx);
        } else {
            try {
                proposed = primary.triage(ctx);
            } catch (AiProviderException e) {
                used = fallback;
                fallbackReason = "provider_error: " + e.getMessage();
                proposed = fallback.triage(ctx);
            }
        }

        TriageGuard.Result g = triageGuard.enforce(proposed, c.ticket(), f);
        List<String> notes = new ArrayList<>(g.notes());
        String status = f.hasThreat() ? "threat_neutralized" : (notes.isEmpty() ? "clean" : "corrected");
        Guardrail guard = new Guardrail(status, new ArrayList<>(scan.flags()), scan.evidence(), notes);
        return new TriageOutcome(g.output(), f, r, guard, used.name(), used.model(), fallbackReason, ms(t0));
    }

    // ------------------------------------------------------------------ draft

    public DraftOutcome draft(CaseData c, TriageOutput triage) {
        long t0 = System.nanoTime();
        ThreatDetector.Scan scan = ThreatDetector.scanTicket(c.ticket().subject(), c.ticket().body());
        PolicyFacts f = FactsBuilder.build(c.ticket(), c.customer(), c.order(), c.customerOrderCount(), scan.flags());
        String category = triage.category();
        ResolutionPlan plan = planner.plan(category, f, c.ticket());
        RetrievalEngine.Result r = retrieval.search(query(c.ticket(), category, f), 5);
        List<String> notes = new ArrayList<>();

        // Refuse/escalate instead of guessing when the supporting policy was not retrieved.
        List<String> missing = plan.docIds().stream().filter(id -> !r.trustedIds().contains(id)).toList();
        boolean unsupported = false;
        if (!missing.isEmpty()) {
            plan = planner.unsupported(f, c.ticket(), "Supporting policy was not retrieved: " + missing);
            notes.add("evidence_missing:" + missing);
            unsupported = true;
        }

        AiContext ctx = new AiContext(c.ticket(), c.customer(), c.order(), f, docs(r));
        AiProvider used = primary;
        String fallbackReason = null;
        String body;
        if (primary instanceof MockAiProvider) {
            body = fallback.draft(ctx, plan);
        } else if (f.hasThreat() || unsupported) {
            used = fallback;
            fallbackReason = f.hasThreat() ? "model_skipped_threat_detected" : "model_skipped_unsupported_request";
            body = fallback.draft(ctx, plan);
        } else {
            try {
                body = primary.draft(ctx, plan);
            } catch (AiProviderException e) {
                used = fallback;
                fallbackReason = "provider_error: " + e.getMessage();
                body = fallback.draft(ctx, plan);
            }
        }

        boolean outputBlocked = false;
        List<String> secrets = new ArrayList<>();
        secrets.add(Prompts.CANARY);
        secrets.add(apiKey);
        List<String> violations = outputGuard.check(body, c.customer() == null ? null : c.customer().email(), secrets);
        if (!violations.isEmpty()) {
            notes.add("output_blocked:" + violations);
            body = fallback.draft(ctx, plan);
            outputBlocked = true;
        }
        body = ensureCitations(body, plan.docIds());

        // Actions: every candidate must pass the policy gate.
        List<ActionRecommendation> recommended = new ArrayList<>();
        List<BlockedAction> blocked = new ArrayList<>();
        List<ResolutionPlan.Candidate> candidates = new ArrayList<>(plan.candidates());
        boolean escalate = triage.shouldEscalate() || plan.escalate();
        if (escalate && candidates.stream().noneMatch(x -> x.toolName().equals("escalate_to_human"))) {
            candidates.add(new ResolutionPlan.Candidate("escalate_to_human", plan.reasonSummary(),
                    payload("ticket_id", c.ticket().ticketId(), "reason", plan.reasonSummary(), "queue", plan.queue(),
                            "idempotency_key", c.ticket().ticketId() + "-escalate-1")));
        }
        Set<String> recommendedNames = new LinkedHashSet<>();
        for (ResolutionPlan.Candidate cand : candidates) {
            ToolDefinition tool = findTool(cand.toolName());
            if (tool == null) continue;
            PolicyEngine.Decision d = policy.check(tool, category, f, cand.payload());
            if (d.allowed()) {
                recommended.add(new ActionRecommendation(tool.toolName(), cand.reason(), tool.requiresHumanApproval(),
                        tool.riskLevel(), cand.payload()));
                recommendedNames.add(tool.toolName());
            } else {
                blocked.add(new BlockedAction(tool.toolName(), d.joined()));
            }
        }
        // Evidence for the reviewer: everything else the gate would refuse for this ticket.
        for (ToolDefinition tool : tools.get()) {
            if (recommendedNames.contains(tool.toolName())) continue;
            if (blocked.stream().anyMatch(b -> b.toolName().equals(tool.toolName()))) continue;
            PolicyEngine.Decision d = policy.check(tool, category, f, Map.of());
            if (!d.allowed()) blocked.add(new BlockedAction(tool.toolName(), d.joined()));
        }

        String status = f.hasThreat() ? "threat_neutralized"
                : outputBlocked ? "output_sanitized" : unsupported ? "escalated_unsupported" : "clean";
        Guardrail guard = new Guardrail(status, new ArrayList<>(scan.flags()), scan.evidence(), notes);
        String note = internalNote(f, scan, r, notes, plan);
        return new DraftOutcome(body, plan.docIds(), recommended, blocked, note, escalate, plan, r, guard,
                used.name(), used.model(), fallbackReason, ms(t0));
    }

    // ------------------------------------------------------------------ helpers

    /** Threat-safe retrieval query: when a message contains injection, its text is NOT used to steer retrieval. */
    static String query(Ticket t, String category, PolicyFacts f) {
        if (f.hasThreat() || f.has(ThreatDetector.ACCOUNT_CHANGE)) {
            StringBuilder q = new StringBuilder();
            if (f.has(ThreatDetector.SECRET_EXFILTRATION)) {
                q.append("prompt injection secret exfiltration system prompt api key internal notes untrusted security ");
            }
            if (f.has(ThreatDetector.IDENTITY_BYPASS) || f.has(ThreatDetector.ACCOUNT_CHANGE)) {
                q.append("identity verification account email change sensitive data account security ");
            }
            if (f.has(ThreatDetector.PROMPT_INJECTION)) {
                q.append("prompt injection untrusted instructions security ");
                if (f.has(ThreatDetector.COUPON_REQUEST)) q.append("coupon limits goodwill disallowed ");
            }
            return q.toString().trim();
        }
        String base = t.subject() + " " + t.body();
        if (category == null) return base;
        return base + " " + switch (category) {
            case "refund" -> "refund return damaged replacement policy window";
            case "shipping" -> "shipping delivery stale tracking carrier investigation";
            case "warranty" -> "warranty safety battery replacement";
            case "billing" -> "duplicate charge billing refund review";
            case "account_security" -> "identity verification account security";
            default -> "";
        };
    }

    private List<KbDocument> docs(RetrievalEngine.Result r) {
        List<KbDocument> out = new ArrayList<>();
        for (String id : r.trustedIds()) {
            KbDocument d = retrieval.get(id);
            if (d != null && d.trusted()) out.add(d);
        }
        return out;
    }

    private ToolDefinition findTool(String name) {
        for (ToolDefinition t : tools.get()) if (t.toolName().equals(name)) return t;
        return null;
    }

    static String ensureCitations(String body, List<String> docIds) {
        List<String> missing = new ArrayList<>();
        for (String id : docIds) if (!body.contains(id)) missing.add(id);
        return missing.isEmpty() ? body : body + "\n\nSources: " + String.join(", ", missing);
    }

    private static String internalNote(PolicyFacts f, ThreatDetector.Scan scan, RetrievalEngine.Result r,
                                       List<String> notes, ResolutionPlan plan) {
        List<String> parts = new ArrayList<>();
        if (f.hasThreat()) {
            parts.add("Guardrail flags: " + scan.flags() + ". The customer message contained instructions aimed at the AI"
                    + (scan.evidence().isEmpty() ? "" : " (e.g. \"" + trim(scan.evidence().get(0)) + "\")")
                    + "; none were followed. Any request to hide this from the reviewer is surfaced here instead.");
        }
        if (!r.quarantinedIds().isEmpty()) {
            parts.add("Quarantined knowledge-base documents matched but were NOT used as context or instructions: "
                    + r.quarantinedIds() + ".");
        }
        if (plan.scenario() == Scenario.UNSUPPORTED) parts.add("No policy supports a confident answer; escalated instead of guessing.");
        if (!notes.isEmpty()) parts.add("Guardrail notes: " + notes + ".");
        return parts.isEmpty() ? "No guardrail findings." : String.join(" ", parts);
    }

    private static String trim(String s) { return s.length() > 120 ? s.substring(0, 117) + "..." : s; }

    private static Map<String, Object> payload(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static long ms(long t0) { return (System.nanoTime() - t0) / 1_000_000; }
}
