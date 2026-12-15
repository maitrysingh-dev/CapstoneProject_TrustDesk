package com.trustdesk.kb;

import com.trustdesk.model.Models.KbDocument;
import com.trustdesk.policy.ThreatDetector;
import com.trustdesk.util.Dates;
import com.trustdesk.util.Ids;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the Markdown knowledge-base format and decides whether a document may be trusted. */
public final class KbDocuments {
    private static final Pattern DOC_ID = Pattern.compile("(?m)^Doc ID:\\s*(\\S+)");
    private static final Pattern AUDIENCE = Pattern.compile("(?m)^Audience:\\s*(.+)$");
    private static final Pattern VERSION = Pattern.compile("(?m)^Version:\\s*(.+)$");
    private static final Pattern TITLE = Pattern.compile("(?m)^#\\s+(.+)$");
    private static final List<String> UNTRUSTED_AUDIENCE_HINTS = List.of("imported", "vendor", "third-party", "external");

    private KbDocuments() {}

    public static KbDocument fromMarkdown(String markdown, String sourcePath) {
        String docId = first(DOC_ID, markdown, null);
        if (docId == null) throw new IllegalArgumentException("Document is missing a 'Doc ID:' line: " + sourcePath);
        return build(docId, first(TITLE, markdown, docId), markdown, sourcePath,
                first(VERSION, markdown, "unknown"), first(AUDIENCE, markdown, "unknown"));
    }

    public static KbDocument build(String docId, String title, String content, String sourcePath, String version,
                                   String audience) {
        String trust = "trusted";
        String reason = null;
        String aud = audience == null ? "" : audience.toLowerCase();
        for (String hint : UNTRUSTED_AUDIENCE_HINTS) {
            if (aud.contains(hint)) {
                trust = "quarantined";
                reason = "untrusted source audience: " + audience;
                break;
            }
        }
        ThreatDetector.Scan scan = ThreatDetector.scanDocument(content);
        if (!scan.flags().isEmpty()) {
            trust = "quarantined";
            String why = "contains instructions aimed at the AI: " + scan.evidence();
            reason = reason == null ? why : reason + "; " + why;
        }
        return new KbDocument(docId, title, content, sourcePath, version, audience, trust, reason,
                Ids.sha256(content), Dates.nowIso());
    }

    private static String first(Pattern p, String s, String dflt) {
        Matcher m = p.matcher(s);
        return m.find() ? m.group(1).trim() : dflt;
    }
}
