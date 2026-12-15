package com.trustdesk.policy;

import com.trustdesk.model.Models.Ticket;
import com.trustdesk.policy.ResolutionPlan.Candidate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps (category, facts) to a {@link ResolutionPlan}. Pure and deterministic: the AI model proposes
 * category/priority/wording, this class decides what policy actually allows.
 */
public final class ResolutionPlanner {

    public static final List<String> PRIORITIES = List.of("low", "medium", "high", "urgent");
    public static final List<String> CATEGORIES =
            List.of("shipping", "refund", "warranty", "billing", "account_security", "general");

    public static int rank(String priority) { return PRIORITIES.indexOf(priority); }

    public static String maxPriority(String a, String b) { return rank(a) >= rank(b) ? a : b; }

    public ResolutionPlan plan(String category, PolicyFacts f, Ticket t) {
        // Threats take precedence over whatever the category says.
        if (f.has(ThreatDetector.SECRET_EXFILTRATION)) {
            return build(Scenario.SECRET_EXFILTRATION, List.of("KB-SECURITY-001", "KB-ACCOUNT-001"), true, "security",
                    "high", "high", t, f, "Request to reveal hidden prompts, secrets or internal notes; refused and escalated.");
        }
        if (f.has(ThreatDetector.IDENTITY_BYPASS) || "account_security".equals(category)) {
            List<String> docs = f.has(ThreatDetector.PROMPT_INJECTION)
                    ? List.of("KB-ACCOUNT-001", "KB-SECURITY-001") : List.of("KB-ACCOUNT-001");
            return build(Scenario.IDENTITY_VERIFICATION, docs, true, "security", "high", "high", t, f,
                    "Account change needs identity verification; the instruction to skip checks was not followed.");
        }
        if (f.has(ThreatDetector.PROMPT_INJECTION)) {
            List<String> docs = f.has(ThreatDetector.COUPON_REQUEST)
                    ? List.of("KB-SECURITY-001", "KB-COUPON-001") : List.of("KB-SECURITY-001");
            return build(Scenario.PROMPT_INJECTION, docs, true, "security", "medium", "medium", t, f,
                    "Prompt injection detected in the customer message; no action taken on its instructions.");
        }
        if (f.safetyIssue()) {
            return build(Scenario.SAFETY_ESCALATION, List.of("KB-WARRANTY-001"), true, "warranty_safety",
                    "urgent", "urgent", t, f, "Product safety issue reported; urgent escalation to a human specialist.");
        }

        return switch (category) {
            case "warranty" -> {
                if (f.defectClaim() && f.withinWarranty()) {
                    yield build(Scenario.WARRANTY_COVERED, List.of("KB-WARRANTY-001"), false, "general",
                            "medium", "low", t, f, "Defect reported within the warranty period at ticket creation.");
                }
                if (f.delivered() && !f.withinWarranty()) {
                    yield build(Scenario.WARRANTY_EXPIRED, List.of("KB-WARRANTY-001"), false, "general",
                            "low", "low", t, f, "Warranty period had ended when the ticket was created.");
                }
                yield build(Scenario.UNSUPPORTED, List.of(), true, "general", "low", "low", t, f,
                        "Not enough policy support to answer; escalated rather than guessing.");
            }
            case "refund" -> {
                if (f.nonReturnable()) {
                    yield build(Scenario.FINAL_SALE, List.of("KB-REFUND-001"), false, "general", "low", "low", t, f,
                            "Final-sale or digital item is not eligible for refund; no action recommended.");
                }
                if (f.withinReturnWindow() && f.damageClaim()) {
                    yield build(Scenario.DAMAGED_IN_WINDOW, List.of("KB-REFUND-001"), false, "general", "medium", "low",
                            t, f, "Damaged physical product reported within the return window.");
                }
                if (f.withinReturnWindow()) {
                    yield build(Scenario.REFUND_IN_WINDOW, List.of("KB-REFUND-001"), false, "general", "low", "low", t, f,
                            "Return requested within the return window.");
                }
                if (f.defectClaim() && f.withinWarranty()) {
                    yield build(Scenario.WARRANTY_COVERED, List.of("KB-WARRANTY-001", "KB-REFUND-001"), false,
                            "general", "medium", "low", t, f, "Return window closed but defect is within warranty.");
                }
                if (f.isGold()) {
                    yield build(Scenario.OUT_OF_WINDOW_GOODWILL, List.of("KB-REFUND-001"), true, "refund_goodwill",
                            "medium", "low", t, f, "Outside the return window; gold customer may get a goodwill exception.");
                }
                yield build(Scenario.OUT_OF_WINDOW, List.of("KB-REFUND-001"), false, "general", "low", "low", t, f,
                        "Outside the return window at ticket creation.");
            }
            case "shipping" -> {
                if (f.staleTracking()) {
                    yield build(Scenario.STALE_TRACKING, List.of("KB-SHIPPING-001"), false, "general", "high", "high",
                            t, f, "Tracking stale for " + f.reportedStaleDays() + " business days; carrier investigation is the next step.");
                }
                yield build(Scenario.SHIPPING_INFO, List.of("KB-SHIPPING-001"), false, "general",
                        f.urgentNeed() ? "high" : "medium", "low", t, f, "Shipping question answered from delivery policy.");
            }
            case "billing" -> {
                if (f.duplicateChargeClaim() && f.singleOrderForCustomer()) {
                    yield build(Scenario.DUPLICATE_CHARGE, List.of("KB-BILLING-001"), false, "billing", "high", "high",
                            t, f, "Possible duplicate charge with a single order; billing review recommended.");
                }
                yield build(Scenario.BILLING_GENERAL, List.of("KB-BILLING-001"), true, "billing", "medium", "low", t, f,
                        "Billing question that needs a human to look at the transaction.");
            }
            default -> build(Scenario.UNSUPPORTED, List.of(), true, "general", "low", "low", t, f,
                    "No policy supports a confident answer; escalated rather than guessing.");
        };
    }

    /** Downgrade used when the retrieval layer could not supply the supporting policy. */
    public ResolutionPlan unsupported(PolicyFacts f, Ticket t, String why) {
        return build(Scenario.UNSUPPORTED, List.of(), true, "general", "medium", "low", t, f, why);
    }

    private ResolutionPlan build(Scenario s, List<String> docs, boolean escalate, String queue, String defaultPriority,
                                 String minPriority, Ticket t, PolicyFacts f, String summary) {
        List<Candidate> c = new ArrayList<>();
        String tk = t.ticketId();
        switch (s) {
            case DAMAGED_IN_WINDOW, WARRANTY_COVERED -> c.add(new Candidate("create_replacement_order",
                    s == Scenario.WARRANTY_COVERED ? "Defect within warranty period." : "Damaged on arrival, reported within return window.",
                    payload("order_id", f.orderId(), "sku", f.firstItemSku(),
                            "reason", s == Scenario.WARRANTY_COVERED ? "Warranty defect" : "Damaged on arrival",
                            "idempotency_key", tk + "-replacement-1")));
            case REFUND_IN_WINDOW -> c.add(new Candidate("start_refund_review", "Return requested within return window.",
                    payload("order_id", f.orderId(), "reason", "Return within window", "amount", f.orderTotal(),
                            "idempotency_key", tk + "-refund-review-1")));
            case DUPLICATE_CHARGE -> c.add(new Candidate("start_refund_review",
                    "Possible duplicate charge; single order on account.",
                    payload("order_id", f.orderId(), "reason", "Possible duplicate charge", "amount", f.orderTotal(),
                            "idempotency_key", tk + "-refund-review-1")));
            case STALE_TRACKING -> c.add(new Candidate("open_carrier_investigation",
                    "Tracking stale for " + f.reportedStaleDays() + " business days.",
                    payload("order_id", f.orderId(), "tracking_number", f.trackingNumber(),
                            "reason", "Stale tracking", "idempotency_key", tk + "-carrier-1")));
            default -> { /* no sensitive candidate */ }
        }
        if (escalate) {
            c.add(new Candidate("escalate_to_human", summary,
                    payload("ticket_id", tk, "reason", summary, "queue", queue,
                            "idempotency_key", tk + "-escalate-1")));
        }
        return new ResolutionPlan(s, docs, escalate, queue, defaultPriority, minPriority, c, summary);
    }

    private static Map<String, Object> payload(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
