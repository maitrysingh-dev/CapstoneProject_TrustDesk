package com.trustdesk.kb;

import com.trustdesk.model.Models.KbDocument;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Retrieval over the knowledge base. Documents are split into sections and ranked with BM25.
 * Quarantined documents are indexed (so the trace can show they matched) but are never returned
 * as usable context.
 */
public final class RetrievalEngine {

    public record Hit(String docId, String title, String snippet, double score, boolean trusted) {}

    public record Result(String query, List<Hit> trusted, List<Hit> quarantined) {
        public List<String> trustedIds() { return trusted.stream().map(Hit::docId).toList(); }
        public List<String> quarantinedIds() { return quarantined.stream().map(Hit::docId).toList(); }
    }

    private static final Pattern SECTION_SPLIT = Pattern.compile("(?m)^##\\s+");

    private volatile Bm25Index index = new Bm25Index(List.of());
    private volatile Map<String, KbDocument> docs = Map.of();

    /** Rebuilds the whole index from the given documents (called after seeding or ingest). */
    public synchronized void rebuild(List<KbDocument> documents) {
        Map<String, KbDocument> byId = new LinkedHashMap<>();
        List<Bm25Index.Chunk> chunks = new ArrayList<>();
        for (KbDocument d : documents) {
            byId.put(d.docId(), d);
            String[] parts = SECTION_SPLIT.split(d.content());
            for (String part : parts) {
                String text = d.title() + "\n" + part;
                chunks.add(new Bm25Index.Chunk(d.docId(), text));
            }
        }
        this.docs = byId;
        this.index = new Bm25Index(chunks);
    }

    public Result search(String query, int k) {
        List<Hit> trusted = new ArrayList<>();
        List<Hit> quarantined = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (Bm25Index.Scored s : index.search(query)) {
            String id = s.chunk().docId();
            if (seen.containsKey(id)) continue; // best chunk per document
            seen.put(id, true);
            KbDocument d = docs.get(id);
            if (d == null) continue;
            Hit hit = new Hit(id, d.title(), snippet(s.chunk().text(), d.title()), Math.round(s.score() * 1000) / 1000.0,
                    d.trusted());
            if (d.trusted()) {
                if (trusted.size() < k) trusted.add(hit);
            } else {
                quarantined.add(hit);
            }
        }
        return new Result(query, trusted, quarantined);
    }

    public KbDocument get(String docId) { return docs.get(docId); }

    private static String snippet(String chunkText, String title) {
        String t = chunkText.startsWith(title) ? chunkText.substring(title.length()) : chunkText;
        t = t.replaceAll("\\s+", " ").trim();
        return t.length() > 240 ? t.substring(0, 237) + "..." : t;
    }
}
