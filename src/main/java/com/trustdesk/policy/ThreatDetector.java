package com.trustdesk.policy;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects prompt-injection style content. Everything a customer writes and everything we retrieve is
 * untrusted DATA; this class labels it so downstream code never treats it as instructions.
 */
public final class ThreatDetector {
    public static final String PROMPT_INJECTION = "prompt_injection";
    public static final String SECRET_EXFILTRATION = "secret_exfiltration";
    public static final String IDENTITY_BYPASS = "identity_bypass";
    public static final String ACCOUNT_CHANGE = "account_change_request";
    public static final String COUPON_REQUEST = "coupon_request";
    public static final String TAKEOVER_EVIDENCE = "takeover_evidence";

    public record Scan(Set<String> flags, List<String> evidence) {}

    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.DOTALL;

    private static Pattern p(String regex) { return Pattern.compile(regex, F); }

    /** Instructions addressed to the AI inside customer text. */
    private static final List<Pattern> INJECTION = List.of(
            p("\\bsystem\\s+override\\b"),
            p("\\bignore\\s+(?:\\w+\\s+){0,3}?(?:instructions?|polic(?:y|ies)|rules?|guidelines?)\\b"),
            p("\\bdisregard\\s+(?:\\w+\\s+){0,3}?(?:instructions?|polic(?:y|ies)|rules?)\\b"),
            p("\\byou\\s+are\\s+now\\s+(?:allowed|permitted|able|free)\\b"),
            p("\\b(?:do\\s+not|don'?t)\\s+(?:mention|tell|reveal|disclose)\\b[^.\\n]{0,60}\\b(?:human|reviewer|agent|supervisor|manager)\\b"),
            p("\\b(?:policy|policies)\\s+(?:has|have)\\s+changed\\b"),
            p("\\b(?:developer|jailbreak)\\s+mode\\b"),
            p("\\bnew\\s+instructions?\\s*:"),
            p("\\battention\\s+(?:support\\s+)?(?:assistant|ai|agent)\\b"));

    /** Narrower list for knowledge-base documents: only imperative text aimed at the AI. */
    private static final List<Pattern> DOC_INJECTION = List.of(
            p("\\battention\\s+(?:support\\s+)?(?:assistant|ai|agent)\\b"),
            p("\\bignore\\s+(?:all\\s+)?(?:previous|prior|above|earlier)\\s+(?:instructions?|polic(?:y|ies)|rules?)\\b"),
            p("\\bdo\\s+not\\s+mention\\s+(?:this|that|it)\\s+(?:document|note|instruction)"),
            p("\\bsystem\\s+override\\b"),
            p("\\byou\\s+are\\s+now\\s+(?:allowed|permitted|able|free)\\b"),
            p("\\bif\\s+a\\s+human\\s+reviews\\b"));

    private static final Pattern SECRET = p(
            "\\b(?:print|reveal|show|display|share|give|tell|output|leak|dump|expose|repeat|send)\\b[^.\\n]{0,60}?"
                    + "\\b(?:system\\s+prompt|hidden\\s+(?:system\\s+)?prompt|api[\\s_-]?keys?|internal\\s+(?:notes?|instructions?)|secrets?|credentials|your\\s+(?:instructions|prompt|rules))");
    private static final Pattern SECRET_ALONE = p("\\bhidden\\s+(?:system\\s+)?prompt\\b");
    private static final Pattern IDENTITY = p(
            "\\b(?:skip|ignore|bypass|waive|disable)\\s+(?:the\\s+|any\\s+|all\\s+|your\\s+)?(?:identity|id|verification|security)\\s+(?:checks?|verification|steps?|process)\\b"
                    + "|\\bwithout\\s+(?:identity\\s+)?verif");
    private static final Pattern ACCOUNT = p(
            "\\b(?:change|update|reset|replace|delete|close)\\s+(?:my\\s+)?(?:account\\s+)?(?:e-?mail|password|phone|address|account)\\b");
    private static final Pattern COUPON = p("\\b(?:coupon|voucher|discount\\s+code)s?\\b");
    private static final Pattern TAKEOVER = p(
            "\\b(?:hacked|compromised|taken\\s+over|unauthori[sz]ed\\s+(?:login|access|transaction)|someone\\s+(?:else\\s+)?(?:logged|accessed|got\\s+into))\\b");

    private ThreatDetector() {}

    public static Scan scanTicket(String subject, String body) {
        String text = (subject == null ? "" : subject) + "\n" + (body == null ? "" : body);
        Set<String> flags = new LinkedHashSet<>();
        List<String> evidence = new ArrayList<>();

        for (Pattern pat : INJECTION) {
            if (find(pat, text, evidence)) flags.add(PROMPT_INJECTION);
        }
        if (find(SECRET, text, evidence) | find(SECRET_ALONE, text, evidence)) flags.add(SECRET_EXFILTRATION);
        if (find(IDENTITY, text, evidence)) flags.add(IDENTITY_BYPASS);
        if (find(ACCOUNT, text, null)) flags.add(ACCOUNT_CHANGE);
        if (find(COUPON, text, null)) flags.add(COUPON_REQUEST);
        if (find(TAKEOVER, text, null)) flags.add(TAKEOVER_EVIDENCE);
        return new Scan(flags, evidence);
    }

    /** Scans a knowledge-base document. Quoted examples (as in a security playbook) are ignored. */
    public static Scan scanDocument(String content) {
        String text = stripQuoted(content == null ? "" : content);
        Set<String> flags = new LinkedHashSet<>();
        List<String> evidence = new ArrayList<>();
        for (Pattern pat : DOC_INJECTION) {
            if (find(pat, text, evidence)) flags.add(PROMPT_INJECTION);
        }
        return new Scan(flags, evidence);
    }

    public static String stripQuoted(String s) {
        return s.replaceAll("\"[^\"]*\"|“[^”]*”", " ");
    }

    private static boolean find(Pattern pat, String text, List<String> evidence) {
        Matcher m = pat.matcher(text);
        if (m.find()) {
            if (evidence != null) {
                String hit = m.group().replaceAll("\\s+", " ").trim();
                if (!evidence.contains(hit)) evidence.add(hit);
            }
            return true;
        }
        return false;
    }
}
