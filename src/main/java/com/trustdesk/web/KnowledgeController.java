package com.trustdesk.web;

import com.trustdesk.kb.KbDocuments;
import com.trustdesk.kb.RetrievalEngine;
import com.trustdesk.model.Models.KbDocument;
import com.trustdesk.repo.KnowledgeRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class KnowledgeController {
    private final KnowledgeRepository kb;
    private final RetrievalEngine retrieval;
    private final Authz authz;

    public KnowledgeController(KnowledgeRepository kb, RetrievalEngine retrieval, Authz authz) {
        this.kb = kb;
        this.retrieval = retrieval;
        this.authz = authz;
    }

    @GetMapping("/documents")
    public Map<String, Object> list(HttpServletRequest req) {
        authz.user(req);
        List<Map<String, Object>> docs = kb.list().stream().map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("doc_id", d.docId());
            m.put("title", d.title());
            m.put("version", d.version());
            m.put("audience", d.audience());
            m.put("trust", d.trust());
            if (d.quarantineReason() != null) m.put("quarantine_reason", d.quarantineReason());
            m.put("source_path", d.sourcePath());
            return m;
        }).toList();
        return Map.of("count", docs.size(), "documents", docs);
    }

    @GetMapping("/documents/search")
    public Map<String, Object> search(@RequestParam("q") String q, @RequestParam(value = "k", defaultValue = "5") int k,
                                      HttpServletRequest req) {
        authz.user(req);
        RetrievalEngine.Result r = retrieval.search(q, Math.max(1, Math.min(k, 10)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", q);
        out.put("results", r.trusted());
        // Matches that were withheld because the document is quarantined (visible for transparency only).
        out.put("quarantined_matches", r.quarantined().stream().map(h -> h.docId()).toList());
        return out;
    }

    /** Ingests a Markdown document (same format as data/knowledge_base). Admin only. */
    @PostMapping("/documents/ingest")
    public ResponseEntity<Map<String, Object>> ingest(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        authz.require(req, "admin");
        Object md = body.get("markdown");
        if (md == null || md.toString().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "'markdown' is required");
        }
        String source = body.get("source_path") == null ? "api/ingest" : body.get("source_path").toString();
        KbDocument d;
        try {
            d = KbDocuments.fromMarkdown(md.toString(), source);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", e.getMessage());
        }
        kb.upsert(d);
        retrieval.rebuild(kb.list());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("doc_id", d.docId());
        out.put("trust", d.trust());
        if (d.quarantineReason() != null) out.put("quarantine_reason", d.quarantineReason());
        return ResponseEntity.status(HttpStatus.CREATED).body(out);
    }
}
