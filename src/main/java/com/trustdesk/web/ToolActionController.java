package com.trustdesk.web;

import com.trustdesk.model.Models.ToolAction;
import com.trustdesk.repo.ActionRepository;
import com.trustdesk.service.ToolActionService;
import com.trustdesk.service.ToolCatalog;
import com.trustdesk.web.AuthFilter.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class ToolActionController {
    private final ToolActionService service;
    private final ActionRepository actions;
    private final ToolCatalog tools;
    private final Authz authz;

    public ToolActionController(ToolActionService service, ActionRepository actions, ToolCatalog tools, Authz authz) {
        this.service = service;
        this.actions = actions;
        this.tools = tools;
        this.authz = authz;
    }

    @GetMapping("/tools")
    public Map<String, Object> tools(HttpServletRequest req) {
        authz.user(req);
        return Map.of("tools", tools.all());
    }

    /** Requests an action. 201 when created, 200 when the idempotency key was already used (replay). */
    @PostMapping("/tool-actions")
    public ResponseEntity<Map<String, Object>> request(@RequestBody Map<String, Object> body,
                                                       @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
                                                       HttpServletRequest req) {
        AuthUser user = authz.require(req, "support_agent", "support_manager", "admin");
        Object ticketId = body.get("ticket_id");
        Object toolName = body.get("tool_name");
        if (ticketId == null || toolName == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "ticket_id and tool_name are required");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = body.get("payload") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        ToolActionService.Result r = service.request(ticketId.toString(), toolName.toString(), payload, headerKey, user.user());
        return ResponseEntity.status(r.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(view(r.action(), r.replayed()));
    }

    @GetMapping("/tool-actions")
    public Map<String, Object> list(@RequestParam(value = "ticket_id", required = false) String ticketId,
                                    HttpServletRequest req) {
        authz.user(req);
        return Map.of("tool_actions", actions.list(ticketId));
    }

    @GetMapping("/tool-actions/{id}")
    public Map<String, Object> get(@PathVariable String id, HttpServletRequest req) {
        authz.user(req);
        Map<String, Object> m = view(service.get(id), false);
        m.put("approvals", service.approvals(id));
        return m;
    }

    /** Approve or reject. Needs the manager or admin role, and the reviewer must not be the requester. */
    @PostMapping("/tool-actions/{id}/approve")
    public Map<String, Object> approve(@PathVariable String id, @RequestBody Map<String, Object> body,
                                       HttpServletRequest req) {
        AuthUser user = authz.require(req, "support_manager", "admin");
        String decision = body.get("decision") == null ? "approved" : body.get("decision").toString();
        String reason = body.get("reason") == null ? null : body.get("reason").toString();
        ToolAction a = service.decide(id, user.user(), decision, reason);
        Map<String, Object> m = view(a, false);
        m.put("approvals", service.approvals(id));
        return m;
    }

    /** Executes an approved action. Safe to call repeatedly: later calls return the stored result. */
    @PostMapping("/tool-actions/{id}/execute")
    public Map<String, Object> execute(@PathVariable String id, HttpServletRequest req) {
        authz.require(req, "support_agent", "support_manager", "admin");
        ToolActionService.Result r = service.execute(id);
        return view(r.action(), r.replayed());
    }

    private static Map<String, Object> view(ToolAction a, boolean replayed) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action_id", a.actionId());
        m.put("ticket_id", a.ticketId());
        m.put("tool_name", a.toolName());
        m.put("status", a.status());
        m.put("risk_level", a.riskLevel());
        m.put("requires_human_approval", a.requiresHumanApproval());
        m.put("requested_by", a.requestedBy());
        m.put("idempotency_key", a.idempotencyKey());
        m.put("payload", a.payload());
        if (a.executionResult() != null) m.put("execution_result", a.executionResult());
        m.put("replayed", replayed);
        m.put("created_at", a.createdAt());
        m.put("updated_at", a.updatedAt());
        return m;
    }
}
