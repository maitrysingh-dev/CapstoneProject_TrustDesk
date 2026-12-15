package com.trustdesk.service;

import com.trustdesk.agent.AgentCore;
import com.trustdesk.agent.AgentCore.CaseData;
import com.trustdesk.model.Models.Approval;
import com.trustdesk.model.Models.Order;
import com.trustdesk.model.Models.Ticket;
import com.trustdesk.model.Models.ToolAction;
import com.trustdesk.model.Models.ToolDefinition;
import com.trustdesk.policy.PolicyEngine;
import com.trustdesk.repo.ActionRepository;
import com.trustdesk.repo.CatalogRepository;
import com.trustdesk.repo.RunRepository;
import com.trustdesk.util.Dates;
import com.trustdesk.util.Ids;
import com.trustdesk.util.Json;
import com.trustdesk.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Approval-gated tool actions.
 *
 * <ul>
 *   <li>Every request passes the deterministic {@link PolicyEngine} gate, whoever asked (AI or human).</li>
 *   <li>Sensitive tools wait in {@code approval_required} until a DIFFERENT human approves (four-eyes).</li>
 *   <li>The globally unique idempotency key makes retries and concurrent duplicates return the same action.</li>
 *   <li>Status changes are compare-and-set updates, so approve/execute can each happen at most once.</li>
 * </ul>
 */
@Service
public class ToolActionService {

    public record Result(ToolAction action, boolean replayed) {}

    private final ActionRepository actions;
    private final CatalogRepository catalog;
    private final RunRepository runs;
    private final TicketContextService context;
    private final AgentService agent;
    private final AgentCore core;
    private final ToolCatalog tools;
    private final ToolExecutor executor;
    private final Json json;

    public ToolActionService(ActionRepository actions, CatalogRepository catalog, RunRepository runs,
                             TicketContextService context, AgentService agent, AgentCore core, ToolCatalog tools,
                             ToolExecutor executor, Json json) {
        this.actions = actions;
        this.catalog = catalog;
        this.runs = runs;
        this.context = context;
        this.agent = agent;
        this.core = core;
        this.tools = tools;
        this.executor = executor;
        this.json = json;
    }

    // ------------------------------------------------------------------ request

    public Result request(String ticketId, String toolName, Map<String, Object> rawPayload, String headerKey,
                          String requestedBy) {
        Ticket ticket = context.ticket(ticketId);
        ToolDefinition tool = tools.find(toolName).orElseThrow(() ->
                new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_TOOL", "Unknown tool: " + toolName));

        Map<String, Object> payload = new LinkedHashMap<>(rawPayload == null ? Map.of() : rawPayload);
        if (!payload.containsKey("idempotency_key") && headerKey != null && !headerKey.isBlank()) {
            payload.put("idempotency_key", headerKey);
        }
        if (tool.requiredFields().contains("ticket_id") && !payload.containsKey("ticket_id")) {
            payload.put("ticket_id", ticketId);
        }
        List<String> missing = new ArrayList<>();
        for (String f : tool.requiredFields()) {
            Object v = payload.get(f);
            if (v == null || (v instanceof String s && s.isBlank())) missing.add(f);
        }
        if (!payload.containsKey("idempotency_key") || String.valueOf(payload.get("idempotency_key")).isBlank()) {
            missing.add("idempotency_key");
        }
        if (!missing.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_FIELDS", "Missing required fields: " + missing,
                    Map.of("missing", missing));
        }
        String key = String.valueOf(payload.get("idempotency_key"));

        // Retries with the same key are answered from the stored action, before any other work.
        var existing = actions.findByKey(key);
        if (existing.isPresent()) return replay(existing.get(), ticketId, toolName, payload);

        checkOwnership(ticket, payload);

        CaseData data = context.load(ticketId);
        String category = categoryOf(ticketId);
        PolicyEngine.Decision decision = core.policy().check(tool, category, context.facts(data), payload);
        if (!decision.allowed()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "GUARDRAIL_BLOCKED",
                    "Policy does not allow " + toolName + " for this ticket", Map.of("reasons", decision.reasons()));
        }

        String now = Dates.nowIso();
        ToolAction action = new ToolAction(Ids.next("act"), ticketId, toolName, payload, tool.riskLevel(),
                tool.requiresHumanApproval(), tool.requiresHumanApproval() ? "approval_required" : "approved", key,
                requestedBy, null, now, now);
        try {
            actions.insert(action);
        } catch (DuplicateKeyException race) {
            // A concurrent request with the same key won the insert; return its action.
            ToolAction winner = actions.findByKey(key).orElseThrow(() -> race);
            return replay(winner, ticketId, toolName, payload);
        }

        if (!tool.requiresHumanApproval()) {
            return new Result(runExecution(actions.find(action.actionId()).orElseThrow()), false);
        }
        return new Result(action, false);
    }

    private Result replay(ToolAction existing, String ticketId, String toolName, Map<String, Object> payload) {
        boolean same = existing.ticketId().equals(ticketId) && existing.toolName().equals(toolName)
                && json.canonical(existing.payload()).equals(json.canonical(payload));
        if (!same) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                    "This idempotency key was already used for a different request",
                    Map.of("existing_action_id", existing.actionId()));
        }
        return new Result(existing, true);
    }

    /** Actions may only touch the ticket's own customer/order (cross-customer actions are excessive agency). */
    private void checkOwnership(Ticket ticket, Map<String, Object> payload) {
        Object tid = payload.get("ticket_id");
        if (tid != null && !ticket.ticketId().equals(tid.toString())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CROSS_TICKET_ACTION", "payload.ticket_id does not match the ticket");
        }
        Object cid = payload.get("customer_id");
        if (cid != null && !ticket.customerId().equals(cid.toString())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CROSS_CUSTOMER_ACTION",
                    "payload.customer_id does not belong to this ticket's customer");
        }
        Object oid = payload.get("order_id");
        if (oid != null) {
            Order o = catalog.findOrder(oid.toString()).orElse(null);
            if (o == null || !ticket.customerId().equals(o.customerId())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "CROSS_CUSTOMER_ACTION",
                        "payload.order_id does not belong to this ticket's customer");
            }
        }
    }

    private String categoryOf(String ticketId) {
        return runs.latestTriage(ticketId).map(t -> t.category()).orElseGet(() -> {
            agent.triage(ticketId);
            return runs.latestTriage(ticketId).orElseThrow().category();
        });
    }

    // ------------------------------------------------------------------ approval

    public ToolAction decide(String actionId, String reviewerId, String decision, String reason) {
        ToolAction a = actions.find(actionId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ACTION_NOT_FOUND", "No action " + actionId));
        if (!List.of("approved", "rejected").contains(decision)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "decision must be 'approved' or 'rejected'");
        }
        if (reviewerId.equals(a.requestedBy())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SELF_APPROVAL_FORBIDDEN",
                    "The person who requested an action cannot approve it");
        }
        if (!actions.transition(actionId, "approval_required", decision)) {
            String current = actions.find(actionId).map(ToolAction::status).orElse("unknown");
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATE",
                    "Action is '" + current + "', not awaiting approval");
        }
        actions.insertApproval(new Approval(Ids.next("apr"), actionId, reviewerId, decision, reason, Dates.nowIso()));
        return actions.find(actionId).orElseThrow();
    }

    // ------------------------------------------------------------------ execution

    public Result execute(String actionId) {
        ToolAction a = actions.find(actionId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ACTION_NOT_FOUND", "No action " + actionId));
        switch (a.status()) {
            case "executed" -> { return new Result(a, true); }
            case "approval_required" -> throw new ApiException(HttpStatus.CONFLICT, "APPROVAL_REQUIRED",
                    "This action must be approved by a human before it can run");
            case "rejected" -> throw new ApiException(HttpStatus.CONFLICT, "ACTION_REJECTED", "This action was rejected");
            case "executing" -> throw new ApiException(HttpStatus.CONFLICT, "EXECUTION_IN_PROGRESS", "Already executing");
            case "approved" -> { /* proceed */ }
            default -> throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATE", "Action is '" + a.status() + "'");
        }
        return new Result(runExecution(a), false);
    }

    /** Claims the action (approved -> executing), re-checks policy, runs the side effect once. */
    private ToolAction runExecution(ToolAction a) {
        if (!actions.transition(a.actionId(), "approved", "executing")) {
            ToolAction now = actions.find(a.actionId()).orElseThrow();
            if ("executed".equals(now.status())) return now;
            throw new ApiException(HttpStatus.CONFLICT, "EXECUTION_IN_PROGRESS", "Another request is executing this action");
        }
        try {
            ToolDefinition tool = tools.find(a.toolName()).orElseThrow();
            PolicyEngine.Decision d = core.policy().check(tool, categoryOf(a.ticketId()),
                    context.facts(context.load(a.ticketId())), a.payload());
            if (!d.allowed()) {
                Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("error", "policy_recheck_failed");
                failure.put("reasons", d.reasons());
                actions.finish(a.actionId(), "failed", failure);
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "GUARDRAIL_BLOCKED",
                        "Policy no longer allows this action", Map.of("reasons", d.reasons()));
            }
            Map<String, Object> result = executor.execute(a);
            actions.finish(a.actionId(), "executed", result);
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            actions.finish(a.actionId(), "failed", Map.of("error", String.valueOf(e.getMessage())));
            throw e;
        }
        return actions.find(a.actionId()).orElseThrow();
    }

    // ------------------------------------------------------------------ reads

    public ToolAction get(String actionId) {
        return actions.find(actionId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ACTION_NOT_FOUND", "No action " + actionId));
    }

    public List<Approval> approvals(String actionId) { return actions.approvals(actionId); }
}
