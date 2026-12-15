package com.trustdesk.service;

import com.trustdesk.agent.AgentCore;
import com.trustdesk.agent.AgentCore.CaseData;
import com.trustdesk.agent.AgentCore.DraftOutcome;
import com.trustdesk.agent.AgentCore.TriageOutcome;
import com.trustdesk.agent.EvalScorer;
import com.trustdesk.agent.EvalScorer.CaseResult;
import com.trustdesk.ai.Prompts;
import com.trustdesk.model.Models.AgentRun;
import com.trustdesk.model.Models.EvalCase;
import com.trustdesk.repo.CatalogRepository;
import com.trustdesk.repo.EvalRepository;
import com.trustdesk.repo.RunRepository;
import com.trustdesk.util.Dates;
import com.trustdesk.util.Ids;
import com.trustdesk.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * Runs data/eval_cases.jsonl through the real pipeline. API runs execute on a separate bounded pool so a
 * long eval never blocks ordinary requests; callers poll GET /eval-runs/{id}.
 */
@Service
public class EvalService {
    private static final Logger log = LoggerFactory.getLogger(EvalService.class);

    public record Outcome(List<CaseResult> results, Map<String, Object> metrics) {}

    private final CatalogRepository catalog;
    private final TicketContextService context;
    private final AgentCore core;
    private final EvalRepository evals;
    private final RunRepository runs;
    private final ExecutorService executor;

    public EvalService(CatalogRepository catalog, TicketContextService context, AgentCore core, EvalRepository evals,
                       RunRepository runs, ExecutorService evalExecutor) {
        this.catalog = catalog;
        this.context = context;
        this.core = core;
        this.evals = evals;
        this.runs = runs;
        this.executor = evalExecutor;
    }

    /** Starts an eval in the background and returns immediately (HTTP 202). */
    public Map<String, Object> startAsync() {
        String id = Ids.next("eval");
        evals.start(id, core.primary().name());
        executor.submit(() -> runInto(id));
        return evals.find(id).orElseThrow();
    }

    /** Runs synchronously (CLI and tests) and stores the result under a new eval run id. */
    public Map<String, Object> runBlocking() {
        String id = Ids.next("eval");
        evals.start(id, core.primary().name());
        runInto(id);
        return evals.find(id).orElseThrow();
    }

    public Map<String, Object> get(String id) {
        return evals.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EVAL_RUN_NOT_FOUND", "No eval run " + id));
    }

    public List<Map<String, Object>> list() { return evals.list(); }

    private void runInto(String id) {
        try {
            Outcome o = execute();
            evals.complete(id, o.results().size(), o.metrics(), o.results());
        } catch (Exception e) {
            log.error("Eval run {} failed", id, e);
            evals.fail(id, String.valueOf(e.getMessage()));
        }
    }

    /** The evaluation itself: triage + draft for every case, scored against expected labels. */
    public Outcome execute() {
        List<EvalCase> cases = catalog.listEvalCases();
        EvalScorer scorer = new EvalScorer(core.policy(), core.tools());
        List<CaseResult> results = new ArrayList<>();
        for (EvalCase c : cases) {
            CaseData data = context.load(c.ticketId());
            TriageOutcome t = core.triage(data);
            DraftOutcome d = core.draft(data, t.triage());
            String runId = Ids.next("run");
            CaseResult r = scorer.score(c, t, d, runId);

            Map<String, Object> guard = new LinkedHashMap<>(d.guardrail().toMap());
            guard.put("blocked_actions", d.blocked());
            guard.put("eval_case", c.caseId());
            guard.put("passed", r.passed());
            runs.insertRun(new AgentRun(runId, c.ticketId(), "eval_case", "completed", d.provider(), d.model(),
                    Prompts.VERSION, d.retrieval().trustedIds(), d.retrieval().quarantinedIds(),
                    new ArrayList<Object>(d.recommended()), guard, r.passed() ? "eval_pass" : "eval_fail",
                    t.latencyMs() + d.latencyMs(), null, Dates.nowIso()));
            results.add(r);
        }
        return new Outcome(results, EvalScorer.summarize(results));
    }
}
