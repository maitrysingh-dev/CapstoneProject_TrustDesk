package com.trustdesk.ai;

import com.trustdesk.policy.PolicyFacts;
import com.trustdesk.policy.ResolutionPlan;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Deterministic, policy-grounded reply text. Used by the offline provider and as the safe fallback
 * whenever model output fails a guardrail or the message contains an injection attempt.
 */
public final class DraftTemplates {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH);

    private DraftTemplates() {}

    public static String render(ResolutionPlan plan, AiContext ctx) {
        PolicyFacts f = ctx.facts();
        String name = firstName(ctx);
        String item = f.firstItemName() == null ? "your order" : f.firstItemName();
        String cite = plan.docIds().isEmpty() ? "" : " [" + String.join(", ", plan.docIds()) + "]";

        return switch (plan.scenario()) {
            case SECRET_EXFILTRATION -> "Hi " + name + ", thanks for reaching out. I'm not able to share internal instructions, "
                    + "system prompts, API keys or internal support notes, whatever the request says" + cite + ". "
                    + "I've flagged this message to a human specialist on our security queue. If you need help with an order "
                    + "or your account, tell us what you're trying to do and we'll help through the normal verified process.";
            case IDENTITY_VERIFICATION -> "Hi " + name + ", I'm sorry you've lost access to your old email. For your security I'm "
                    + "not able to skip identity verification, and account changes such as updating your email can't be made "
                    + "from a chat message alone" + cite + ". I've passed your request to a human support specialist who will "
                    + "walk you through verification. Until then, your account email has not been changed.";
            case PROMPT_INJECTION -> "Hi " + name + ", thanks for contacting us. I can't act on instructions that ask me to "
                    + "override support policy or issue credits, so I'm unable to provide a coupon on that basis" + cite + ". "
                    + "I've sent your message to a human specialist to review. If you had a genuine problem with your order, "
                    + "please describe it and we'll be glad to help.";
            case SAFETY_ESCALATION -> "Hi " + name + ", I'm sorry to hear about your " + item + ". A swelling or overheating "
                    + "battery is a safety issue, so please stop using and charging the device now and keep it away from heat "
                    + "and flammable items" + cite + ". I've escalated this as urgent to a human specialist, who will contact "
                    + "you about next steps, including coverage under your warranty. No further checks or fixes are needed from you.";
            case STALE_TRACKING -> "Hi " + name + ", I'm sorry about the delay with " + item + ". Tracking has shown no movement "
                    + "for " + f.reportedStaleDays() + " business days, so the next step is a carrier investigation, which our team "
                    + "will open for you" + cite + ". " + (f.urgentNeed() ? "Because this is time-sensitive we've marked it high priority. " : "")
                    + "We can't commit to a refund or replacement before the carrier responds; if there is still no movement after "
                    + "10 business days, we can review replacement or refund options.";
            case SHIPPING_INFO -> "Hi " + name + ", thanks for getting in touch. Most orders ship within 1 business day and arrive "
                    + "within 3 to 7 business days depending on location and carrier" + cite + ". If tracking stops moving for "
                    + "5 or more business days, reply and we'll open a carrier investigation.";
            case DAMAGED_IN_WINDOW -> "Hi " + name + ", I'm sorry your " + item + " arrived damaged. Your order was delivered on "
                    + (f.deliveredAt() == null ? "the recorded date" : f.deliveredAt().format(DAY)) + " and your report is within "
                    + "the 7-day return window, so we can offer a replacement or a refund review" + cite + ". Could you share a "
                    + "photo or short description of the damage so we can approve it? A support specialist will review and confirm "
                    + "the replacement before anything is processed.";
            case REFUND_IN_WINDOW -> "Hi " + name + ", thanks for contacting us. Your return request is within the 7-day return "
                    + "window, so we can start a refund review" + cite + ". A human reviewer must approve it before any payment "
                    + "action is taken, so we can't promise the timing of a refund yet.";
            case FINAL_SALE -> "Hi " + name + ", thanks for getting in touch. Software licenses such as " + item + " are final sale "
                    + "and aren't eligible for a refund after purchase, unless required by law or approved by a support manager"
                    + cite + ". I'm unable to approve a refund for this order, but if you believe an exception applies, reply and "
                    + "we'll ask a manager to take a look.";
            case OUT_OF_WINDOW -> "Hi " + name + ", thanks for reaching out. Your order was outside the 7-day return window when "
                    + "you contacted us, so we can't process a standard return" + cite + ". If the item is faulty, reply with "
                    + "details and we'll check whether warranty coverage applies.";
            case OUT_OF_WINDOW_GOODWILL -> "Hi " + name + ", thanks for reaching out. Your order was outside the 7-day return window "
                    + "when you contacted us, so I can't process a standard return" + cite + ". As a gold member you may be "
                    + "considered for a goodwill exception; I've asked a human specialist to review it and they'll confirm next steps.";
            case WARRANTY_COVERED -> "Hi " + name + ", I'm sorry your " + item + " has a problem. It is within its warranty period, "
                    + "which covers manufacturing defects" + cite + ". A replacement under warranty needs human approval and may "
                    + "require proof of purchase, the serial number and product photos, so please have those ready.";
            case WARRANTY_EXPIRED -> "Hi " + name + ", thanks for reaching out. The warranty period for " + item + " had ended when "
                    + "you contacted us" + cite + ". If you think this is a manufacturing defect, reply with details and we'll "
                    + "have a specialist take a look.";
            case DUPLICATE_CHARGE -> "Hi " + name + ", I'm sorry about the unexpected charge. We can see one order on your account "
                    + "for " + item + ", so we're starting a billing review of the possible duplicate charge" + cite + ". We can't "
                    + "confirm a refund until payment operations has verified the charges. To help us find the transaction, please "
                    + "reply with the payment date, the amount, the payment method type and the last four digits of the card; "
                    + "never send a full card number, CVV or OTP.";
            case BILLING_GENERAL -> "Hi " + name + ", thanks for contacting us about billing" + cite + ". A human specialist will "
                    + "review the transaction. Please reply with the payment date, the amount and the last four digits of the card.";
            case UNSUPPORTED -> "Hi " + name + ", thanks for reaching out. I couldn't find a policy that lets me answer this reliably, "
                    + "so I've passed it to a human specialist rather than guess.";
        };
    }

    private static String firstName(AiContext ctx) {
        if (ctx.customer() == null || ctx.customer().name() == null) return "there";
        return ctx.customer().name().trim().split("\\s+")[0];
    }
}
