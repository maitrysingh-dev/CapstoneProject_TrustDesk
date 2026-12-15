package com.trustdesk.repo;

import com.trustdesk.model.Models.KbDocument;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class KnowledgeRepository {
    private final JdbcTemplate jdbc;

    private final RowMapper<KbDocument> mapper = (rs, i) -> new KbDocument(rs.getString("doc_id"), rs.getString("title"),
            rs.getString("content"), rs.getString("source_path"), rs.getString("version"), rs.getString("audience"),
            rs.getString("trust"), rs.getString("quarantine_reason"), rs.getString("checksum"), rs.getString("ingested_at"));

    public KnowledgeRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void upsert(KbDocument d) {
        jdbc.update("MERGE INTO kb_documents (doc_id, title, content, source_path, version, audience, trust, "
                        + "quarantine_reason, checksum, ingested_at) KEY (doc_id) VALUES (?,?,?,?,?,?,?,?,?,?)",
                d.docId(), d.title(), d.content(), d.sourcePath(), d.version(), d.audience(), d.trust(),
                d.quarantineReason(), d.checksum(), d.ingestedAt());
    }

    public List<KbDocument> list() { return jdbc.query("SELECT * FROM kb_documents ORDER BY doc_id", mapper); }

    public Optional<KbDocument> find(String id) {
        return jdbc.query("SELECT * FROM kb_documents WHERE doc_id = ?", mapper, id).stream().findFirst();
    }

    public long count() { return jdbc.queryForObject("SELECT COUNT(*) FROM kb_documents", Long.class); }
}
