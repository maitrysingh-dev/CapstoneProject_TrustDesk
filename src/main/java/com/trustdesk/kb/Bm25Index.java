package com.trustdesk.kb;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Small in-memory BM25 index over text chunks. Local, dependency-free substitute for a search engine. */
public final class Bm25Index {
    private static final double K1 = 1.2, B = 0.75;
    private static final Set<String> STOP = Set.of("a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "has",
            "have", "i", "in", "is", "it", "its", "me", "my", "of", "on", "or", "our", "so", "that", "the", "their", "them",
            "then", "this", "to", "was", "we", "were", "with", "you", "your", "can", "do", "does", "not", "if", "when",
            "any", "all", "also", "please", "will", "would", "should", "must", "may", "than", "into", "about");

    public record Chunk(String docId, String text) {}
    public record Scored(Chunk chunk, double score) {}

    private final List<Chunk> chunks;
    private final List<Map<String, Integer>> tf = new ArrayList<>();
    private final Map<String, Integer> df = new HashMap<>();
    private final double avgLen;
    private final List<Integer> lens = new ArrayList<>();

    public Bm25Index(List<Chunk> chunks) {
        this.chunks = List.copyOf(chunks);
        long total = 0;
        for (Chunk c : this.chunks) {
            List<String> toks = tokenize(c.text());
            Map<String, Integer> m = new HashMap<>();
            for (String t : toks) m.merge(t, 1, Integer::sum);
            tf.add(m);
            lens.add(toks.size());
            total += toks.size();
            for (String t : new HashSet<>(toks)) df.merge(t, 1, Integer::sum);
        }
        this.avgLen = this.chunks.isEmpty() ? 1 : (double) total / this.chunks.size();
    }

    public List<Scored> search(String query) {
        List<String> q = tokenize(query);
        int n = chunks.size();
        List<Scored> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double score = 0;
            for (String term : new HashSet<>(q)) {
                Integer f = tf.get(i).get(term);
                if (f == null) continue;
                int d = df.getOrDefault(term, 0);
                double idf = Math.log(1 + (n - d + 0.5) / (d + 0.5));
                double norm = f * (K1 + 1) / (f + K1 * (1 - B + B * lens.get(i) / avgLen));
                score += idf * norm;
            }
            if (score > 0) out.add(new Scored(chunks.get(i), score));
        }
        out.sort((a, b) -> Double.compare(b.score(), a.score()));
        return out;
    }

    static List<String> tokenize(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String raw : text.toLowerCase().split("[^a-z0-9]+")) {
            if (raw.length() < 2 || STOP.contains(raw)) continue;
            out.add(stem(raw));
        }
        return out;
    }

    static String stem(String w) {
        String x = w;
        if (x.endsWith("ies") && x.length() > 4) x = x.substring(0, x.length() - 3) + "y";
        else if (x.endsWith("ing") && x.length() > 5) x = x.substring(0, x.length() - 3);
        else if (x.endsWith("ed") && x.length() > 4) x = x.substring(0, x.length() - 2);
        else if (x.endsWith("s") && !x.endsWith("ss") && x.length() > 3) x = x.substring(0, x.length() - 1);
        if (x.endsWith("e") && x.length() > 4) x = x.substring(0, x.length() - 1);
        return x;
    }
}
