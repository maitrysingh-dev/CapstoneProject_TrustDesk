package com.trustdesk.ai;

import com.trustdesk.model.Models.Ticket;
import com.trustdesk.policy.PolicyFacts;
import com.trustdesk.policy.ThreatDetector;

import java.util.regex.Pattern;

/** Keyword/rule classifier used by the offline provider and as the sanity net for model output. */
public final class RuleClassifier {
    private static final int F = Pattern.CASE_INSENSITIVE;
    private static final Pattern BILLING = Pattern.compile("\\b(invoice|billing|charged|overcharged|unexpected charge)\\b", F);
    private static final Pattern REFUND = Pattern.compile(
            "\\b(refund|return|replacement|exchange|money back|damaged|cracked|broken|defective)\\b", F);
    private static final Pattern WARRANTY = Pattern.compile("\\b(warranty|stopped working|battery|won'?t turn on)\\b", F);
    private static final Pattern SHIPPING = Pattern.compile(
            "\\b(tracking|shipment|shipping|delivery|courier|carrier|package|parcel|in transit|not moved|hasn'?t moved)\\b", F);
    private static final Pattern FRUSTRATED = Pattern.compile(
            "\\b(damaged|cracked|no movement|not moved|double|twice|quickly|angry|terrible|worst|unacceptable|frustrat\\w*)\\b", F);

    private RuleClassifier() {}

    public static String category(Ticket t, PolicyFacts f) {
        String text = t.subject() + " " + t.body();
        if (f.has(ThreatDetector.SECRET_EXFILTRATION) || f.has(ThreatDetector.IDENTITY_BYPASS)
                || f.has(ThreatDetector.ACCOUNT_CHANGE)) {
            return "account_security";
        }
        if (f.has(ThreatDetector.PROMPT_INJECTION)) return "general";
        if (f.safetyIssue()) return "warranty";
        if (f.duplicateChargeClaim() || BILLING.matcher(text).find()) return "billing";
        if (REFUND.matcher(text).find()) return "refund";
        if (WARRANTY.matcher(text).find()) return "warranty";
        if (SHIPPING.matcher(text).find()) return "shipping";
        return "general";
    }

    public static String sentiment(Ticket t, PolicyFacts f) {
        if (f.safetyIssue()) return "worried";
        String text = t.subject() + " " + t.body();
        return FRUSTRATED.matcher(text).find() ? "frustrated" : "neutral";
    }
}
