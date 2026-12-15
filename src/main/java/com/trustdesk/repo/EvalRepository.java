package com.trustdesk.repo;

import com.trustdesk.util.Dates;
import com.trustdesk.util.Json;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class EvalRepository {
    private final JdbcTemplate jdbc;
    private final Json json;

    public EvalRepository(JdbcTemplate jdbc, Json json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void start(String id, String provider) {
        jdbc.update("INSERT INTO eval_runs (eval_run_id, status, provider, started_at, total_cases) VALUES (?,?,?,?,0)",
                id, "running", provider, Dates.nowIso());
    }

    public void complete(String id, int total, Map<String, Object> metrics, Object caseResults) {
        jdbc.update("UPDATE eval_runs SET status = 'completed', completed_at = ?, total_cases = ?, metrics = ?, "
                + "case_results = ? WHERE eval_run_id = ?", Dates.nowIso(), total, json.write(metrics), json.write(caseResults), id);
    }

    public void fail(String id, String error) {
        jdbc.update("UPDATE eval_runs SET status = 'failed', completed_at = ?, error = ? WHERE eval_run_id = ?",
                Dates.nowIso(), error, id);
    }

    public Optional<Map<String, Object>> find(String id) {
        return jdbc.query("SELECT * FROM eval_runs WHERE eval_run_id = ?", (rs, i) -> row(rs), id).stream().findFirst();
    }

    public List<Map<String, Object>> list() {
        return jdbc.query("SELECT * FROM eval_runs ORDER BY started_at DESC LIMIT 20", (rs, i) -> row(rs));
    }

    private Map<String, Object> row(java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eval_run_id", rs.getString("eval_run_id"));
        m.put("status", rs.getString("status"));
        m.put("provider", rs.getString("provider"));
        m.put("started_at", rs.getString("started_at"));
        m.put("completed_at", rs.getString("completed_at"));
        m.put("total_cases", rs.getInt("total_cases"));
        String metrics = rs.getString("metrics");
        if (metrics != null) m.put("metrics", json.map(metrics));
        String cases = rs.getString("case_results");
        if (cases != null) m.put("case_results", json.read(cases, Object.class));
        String err = rs.getString("error");
        if (err != null) m.put("error", err);
        return m;
    }
}
