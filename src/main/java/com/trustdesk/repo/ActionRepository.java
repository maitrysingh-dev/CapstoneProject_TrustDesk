package com.trustdesk.repo;

import com.trustdesk.model.Models.Approval;
import com.trustdesk.model.Models.ToolAction;
import com.trustdesk.util.Dates;
import com.trustdesk.util.Json;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Tool actions, approvals. Status changes are compare-and-set so concurrent requests cannot double-apply. */
@Repository
public class ActionRepository {
    private final JdbcTemplate jdbc;
    private final Json json;
    private final RowMapper<ToolAction> actionMapper;

    private final RowMapper<Approval> approvalMapper = (rs, i) -> new Approval(rs.getString("approval_id"),
            rs.getString("action_id"), rs.getString("reviewer_id"), rs.getString("decision"), rs.getString("reason"),
            rs.getString("created_at"));

    public ActionRepository(JdbcTemplate jdbc, Json json) {
        this.jdbc = jdbc;
        this.json = json;
        this.actionMapper = (rs, i) -> new ToolAction(rs.getString("action_id"), rs.getString("ticket_id"),
                rs.getString("tool_name"), json.map(rs.getString("payload")), rs.getString("risk_level"),
                rs.getBoolean("requires_human_approval"), rs.getString("status"), rs.getString("idempotency_key"),
                rs.getString("requested_by"), json.map(rs.getString("execution_result")), rs.getString("created_at"),
                rs.getString("updated_at"));
    }

    /** @throws org.springframework.dao.DuplicateKeyException when the idempotency key already exists. */
    public void insert(ToolAction a) {
        jdbc.update("INSERT INTO tool_actions (action_id, ticket_id, tool_name, payload, risk_level, "
                        + "requires_human_approval, status, idempotency_key, requested_by, execution_result, created_at, "
                        + "updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                a.actionId(), a.ticketId(), a.toolName(), json.write(a.payload()), a.riskLevel(),
                a.requiresHumanApproval(), a.status(), a.idempotencyKey(), a.requestedBy(),
                a.executionResult() == null ? null : json.write(a.executionResult()), a.createdAt(), a.updatedAt());
    }

    public Optional<ToolAction> find(String id) {
        return jdbc.query("SELECT * FROM tool_actions WHERE action_id = ?", actionMapper, id).stream().findFirst();
    }

    public Optional<ToolAction> findByKey(String key) {
        return jdbc.query("SELECT * FROM tool_actions WHERE idempotency_key = ?", actionMapper, key).stream().findFirst();
    }

    public List<ToolAction> list(String ticketId) {
        if (ticketId == null) return jdbc.query("SELECT * FROM tool_actions ORDER BY created_at DESC LIMIT 200", actionMapper);
        return jdbc.query("SELECT * FROM tool_actions WHERE ticket_id = ? ORDER BY created_at DESC", actionMapper, ticketId);
    }

    /** Atomically moves an action from one status to another. Returns false if it was not in {@code from}. */
    public boolean transition(String actionId, String from, String to) {
        return jdbc.update("UPDATE tool_actions SET status = ?, updated_at = ? WHERE action_id = ? AND status = ?",
                to, Dates.nowIso(), actionId, from) == 1;
    }

    public void finish(String actionId, String status, Map<String, Object> result) {
        jdbc.update("UPDATE tool_actions SET status = ?, execution_result = ?, updated_at = ? WHERE action_id = ?",
                status, json.write(result), Dates.nowIso(), actionId);
    }

    public void insertApproval(Approval a) {
        jdbc.update("INSERT INTO approvals (approval_id, action_id, reviewer_id, decision, reason, created_at) "
                        + "VALUES (?,?,?,?,?,?)",
                a.approvalId(), a.actionId(), a.reviewerId(), a.decision(), a.reason(), a.createdAt());
    }

    public List<Approval> approvals(String actionId) {
        return jdbc.query("SELECT * FROM approvals WHERE action_id = ? ORDER BY created_at", approvalMapper, actionId);
    }
}
