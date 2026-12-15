package com.trustdesk.repo;

import com.fasterxml.jackson.core.type.TypeReference;
import com.trustdesk.model.Models.ActionRecommendation;
import com.trustdesk.model.Models.AgentRun;
import com.trustdesk.model.Models.BlockedAction;
import com.trustdesk.model.Models.Draft;
import com.trustdesk.model.Models.TriageResult;
import com.trustdesk.util.Json;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** AI run traces, triage results and drafts. */
@Repository
public class RunRepository {
    private final JdbcTemplate jdbc;
    private final Json json;
    private final RowMapper<AgentRun> runMapper;
    private final RowMapper<Draft> draftMapper;

    private final RowMapper<TriageResult> triageMapper = (rs, i) -> new TriageResult(rs.getString("run_id"),
            rs.getString("ticket_id"), rs.getString("category"), rs.getString("priority"), rs.getString("sentiment"),
            rs.getBoolean("should_escalate"), rs.getString("reason_summary"), rs.getString("created_at"));

    public RunRepository(JdbcTemplate jdbc, Json json) {
        this.jdbc = jdbc;
        this.json = json;
        this.runMapper = (rs, i) -> new AgentRun(rs.getString("run_id"), rs.getString("ticket_id"),
                rs.getString("run_type"), rs.getString("status"), rs.getString("provider"), rs.getString("model"),
                rs.getString("prompt_version"), json.stringList(rs.getString("retrieved_doc_ids")),
                json.stringList(rs.getString("quarantined_doc_ids")),
                json.read(rs.getString("tool_calls"), new TypeReference<List<Object>>() {}),
                json.map(rs.getString("guardrail_results")), rs.getString("final_status"), rs.getLong("latency_ms"),
                rs.getString("error"), rs.getString("created_at"));
        this.draftMapper = (rs, i) -> new Draft(rs.getString("draft_id"), rs.getString("ticket_id"), rs.getString("run_id"),
                rs.getString("status"), rs.getString("body"), json.stringList(rs.getString("citations")),
                json.read(rs.getString("recommended_actions"), new TypeReference<List<ActionRecommendation>>() {}),
                json.read(rs.getString("blocked_actions"), new TypeReference<List<BlockedAction>>() {}),
                rs.getString("internal_note"), rs.getBoolean("should_escalate"), rs.getString("created_at"));
    }

    // ---- runs ----
    public void insertRun(AgentRun r) {
        jdbc.update("INSERT INTO agent_runs (run_id, ticket_id, run_type, status, provider, model, prompt_version, "
                        + "retrieved_doc_ids, quarantined_doc_ids, tool_calls, guardrail_results, final_status, latency_ms, "
                        + "error, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.runId(), r.ticketId(), r.runType(), r.status(), r.provider(), r.model(), r.promptVersion(),
                json.write(r.retrievedDocIds()), json.write(r.quarantinedDocIds()), json.write(r.toolCalls()),
                json.write(r.guardrailResults()), r.finalStatus(), r.latencyMs(), r.error(), r.createdAt());
    }

    public Optional<AgentRun> findRun(String id) {
        return jdbc.query("SELECT * FROM agent_runs WHERE run_id = ?", runMapper, id).stream().findFirst();
    }

    public List<AgentRun> listRuns(String ticketId) {
        if (ticketId == null) return jdbc.query("SELECT * FROM agent_runs ORDER BY created_at DESC LIMIT 200", runMapper);
        return jdbc.query("SELECT * FROM agent_runs WHERE ticket_id = ? ORDER BY created_at DESC", runMapper, ticketId);
    }

    // ---- triage ----
    public void insertTriage(TriageResult t) {
        jdbc.update("INSERT INTO triage_results (run_id, ticket_id, category, priority, sentiment, should_escalate, "
                        + "reason_summary, created_at) VALUES (?,?,?,?,?,?,?,?)",
                t.runId(), t.ticketId(), t.category(), t.priority(), t.sentiment(), t.shouldEscalate(), t.reasonSummary(),
                t.createdAt());
    }

    public Optional<TriageResult> latestTriage(String ticketId) {
        return jdbc.query("SELECT * FROM triage_results WHERE ticket_id = ? ORDER BY created_at DESC LIMIT 1",
                triageMapper, ticketId).stream().findFirst();
    }

    // ---- drafts ----
    public void insertDraft(Draft d) {
        jdbc.update("INSERT INTO drafts (draft_id, ticket_id, run_id, status, body, citations, recommended_actions, "
                        + "blocked_actions, internal_note, should_escalate, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                d.draftId(), d.ticketId(), d.runId(), d.status(), d.body(), json.write(d.citations()),
                json.write(d.recommendedActions()), json.write(d.blockedActions()), d.internalNote(), d.shouldEscalate(),
                d.createdAt());
    }

    public List<Draft> listDrafts(String ticketId) {
        return jdbc.query("SELECT * FROM drafts WHERE ticket_id = ? ORDER BY created_at DESC", draftMapper, ticketId);
    }

    public Optional<Draft> findDraft(String id) {
        return jdbc.query("SELECT * FROM drafts WHERE draft_id = ?", draftMapper, id).stream().findFirst();
    }

    public Map<String, Object> counts() {
        return Map.of("agent_runs", jdbc.queryForObject("SELECT COUNT(*) FROM agent_runs", Long.class),
                "drafts", jdbc.queryForObject("SELECT COUNT(*) FROM drafts", Long.class));
    }
}
