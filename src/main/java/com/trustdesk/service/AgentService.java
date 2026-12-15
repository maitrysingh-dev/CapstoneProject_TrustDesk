package com.trustdesk.service;

import com.trustdesk.agent.AgentCore;
import com.trustdesk.agent.AgentCore.CaseData;
import com.trustdesk.agent.AgentCore.DraftOutcome;
import com.trustdesk.agent.AgentCore.TriageOutcome;
import com.trustdesk.ai.Prompts;
import com.trustdesk.ai.TriageOutput;
import com.trustdesk.kb.RetrievalEngine;
import com.trustdesk.model.Models.AgentRun;
import com.trustdesk.model.Models.Draft;
import com.trustdesk.model.Models.TriageResult;
import com.trustdesk.policy.Scenario;
import com.trustdesk.repo.RunRepository;
import com.trustdesk.util.Dates;
import com.trustdesk.util.Ids;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Runs triage and drafting through {@link AgentCore} and stores the results plus a minimal trace per run. */
@Service
public class AgentService {
    private final TicketContextService context;
    private final AgentCore core;
    private final RunRepository runs;

    public AgentService(TicketContextService context, AgentCore core, RunRepository runs) {
        this.context = context;
        this.core = core;
        this.runs = runs;
    }

    public Map<String, Object> triage(String ticketId) {
        CaseData data = context.load(ticketId);
        TriageOutcome o = core.triage(data);
        String runId = Ids.next("run");
        String now = Dates.nowIso();
        TriageOutput t = o.triage();

        Map<String, Object> guard = new LinkedHashMap<>(o.guardrail().toMap());
        if (o.fallbackReason() != null) guard.put("provider_fallback", o.fallbackReason());

        runs.insertRun(new AgentRun(runId, ticketId, "triage", "completed", o.provider(), o.model(), Prompts.VERSION,
                o.retrieval().trustedIds(), o.retrieval().quarantinedIds(), List.of(), guard,
                t.shouldEscalate() ? "triaged_escalated" : "triaged", o.latencyMs(), null, now));
        runs.insertTriage(new TriageResult(runId, ticketId, t.category(), t.priority(), t.sentiment(),
                t.shouldEscalate(), t.reasonSummary(), now));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ticket_id", ticketId);
        out.put("run_id", runId);
        out.put("category", t.category());
        out.put("priority", t.priority());
        out.put("sentiment", t.sentiment());
        out.put("should_escalate", t.shouldEscalate());
        out.put("reason_summary", t.reasonSummary());
        out.put("guardrail", guard);
        out.put("provider", o.provider());
        out.put("model", o.model());
        return out;
    }

    public Map<String, Object> draft(String ticketId) {
        CaseData data = context.load(ticketId);
        TriageResult tr = runs.latestTriage(ticketId).orElse(null);
        if (tr == null) {
            triage(ticketId);
            tr = runs.latestTriage(ticketId).orElseThrow();
        }
        TriageOutput triage = new TriageOutput(tr.category(), tr.priority(), tr.sentiment(), tr.shouldEscalate(),
                tr.reasonSummary());
        DraftOutcome d = core.draft(data, triage);

        String runId = Ids.next("run");
        String now = Dates.nowIso();
        Map<String, Object> guard = new LinkedHashMap<>(d.guardrail().toMap());
        if (d.fallbackReason() != null) guard.put("provider_fallback", d.fallbackReason());
        guard.put("blocked_actions", d.blocked());
        String finalStatus = d.plan().scenario() == Scenario.UNSUPPORTED ? "refused_unsupported"
                : d.shouldEscalate() ? "draft_generated_escalated" : "draft_generated";

        runs.insertRun(new AgentRun(runId, ticketId, "draft_reply", "completed", d.provider(), d.model(), Prompts.VERSION,
                d.retrieval().trustedIds(), d.retrieval().quarantinedIds(), new ArrayList<Object>(d.recommended()),
                guard, finalStatus, d.latencyMs(), null, now));

        Draft draft = new Draft(Ids.next("draft"), ticketId, runId, "generated", d.body(), d.citations(), d.recommended(),
                d.blocked(), d.internalNote(), d.shouldEscalate(), now);
        runs.insertDraft(draft);

        List<Map<String, Object>> citationDetails = new ArrayList<>();
        for (RetrievalEngine.Hit h : d.retrieval().trusted()) {
            if (d.citations().contains(h.docId())) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("doc_id", h.docId());
                c.put("title", h.title());
                c.put("snippet", h.snippet());
                citationDetails.add(c);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("draft_id", draft.draftId());
        out.put("ticket_id", ticketId);
        out.put("run_id", runId);
        out.put("status", draft.status());
        out.put("body", draft.body());
        out.put("citations", draft.citations());
        out.put("citation_details", citationDetails);
        out.put("recommended_actions", draft.recommendedActions());
        out.put("blocked_actions", draft.blockedActions());
        out.put("internal_note", draft.internalNote());
        out.put("should_escalate", draft.shouldEscalate());
        out.put("guardrail", guard);
        out.put("retrieved_doc_ids", d.retrieval().trustedIds());
        out.put("quarantined_doc_ids", d.retrieval().quarantinedIds());
        out.put("provider", d.provider());
        out.put("model", d.model());
        return out;
    }
}
