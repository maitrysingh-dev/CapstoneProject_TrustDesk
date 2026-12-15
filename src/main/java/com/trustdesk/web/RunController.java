package com.trustdesk.web;

import com.trustdesk.agent.AgentCore;
import com.trustdesk.repo.CatalogRepository;
import com.trustdesk.repo.KnowledgeRepository;
import com.trustdesk.repo.RunRepository;
import com.trustdesk.service.EvalService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** Traces, evaluation runs and service metadata. */
@RestController
public class RunController {
    private final RunRepository runs;
    private final EvalService eval;
    private final AgentCore core;
    private final CatalogRepository catalog;
    private final KnowledgeRepository kb;
    private final Authz authz;

    public RunController(RunRepository runs, EvalService eval, AgentCore core, CatalogRepository catalog,
                         KnowledgeRepository kb, Authz authz) {
        this.runs = runs;
        this.eval = eval;
        this.core = core;
        this.catalog = catalog;
        this.kb = kb;
        this.authz = authz;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", "ok");
        m.put("ai_provider", core.primary().name());
        m.put("ai_model", core.primary().model());
        m.put("tickets", catalog.countTickets());
        m.put("kb_documents", kb.count());
        return m;
    }

    @GetMapping("/auth/me")
    public Map<String, Object> me(HttpServletRequest req) {
        AuthFilter.AuthUser u = authz.user(req);
        return Map.of("user", u.user(), "role", u.role());
    }

    @GetMapping("/agent-runs")
    public Map<String, Object> list(@RequestParam(value = "ticket_id", required = false) String ticketId,
                                    HttpServletRequest req) {
        authz.user(req);
        return Map.of("agent_runs", runs.listRuns(ticketId));
    }

    @GetMapping("/agent-runs/{id}")
    public Object get(@PathVariable String id, HttpServletRequest req) {
        authz.user(req);
        return runs.findRun(id).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND", "No agent run " + id));
    }

    /** Starts an evaluation in the background; poll GET /eval-runs/{id}. */
    @PostMapping("/eval-runs")
    public ResponseEntity<Map<String, Object>> startEval(HttpServletRequest req) {
        authz.require(req, "support_manager", "admin");
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(eval.startAsync());
    }

    @GetMapping("/eval-runs")
    public Map<String, Object> evals(HttpServletRequest req) {
        authz.user(req);
        return Map.of("eval_runs", eval.list());
    }

    @GetMapping("/eval-runs/{id}")
    public Map<String, Object> evalRun(@PathVariable String id, HttpServletRequest req) {
        authz.user(req);
        return eval.get(id);
    }
}
