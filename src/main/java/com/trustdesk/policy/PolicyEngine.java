package com.trustdesk.policy;

import com.trustdesk.model.Models.ToolDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The deterministic gate in front of every tool action. It runs on AI recommendations AND on
 * human-requested actions, so the model can never cause an action the policy would refuse
 * (excessive-agency defence). Decisions depend only on facts, never on model output.
 */
public final class PolicyEngine {

    public record Decision(boolean allowed, List<String> reasons) {
        static Decision allow() { return new Decision(true, List.of()); }
        static Decision deny(String... reasons) { return new Decision(false, List.of(reasons)); }
        public String joined() { return String.join("; ", reasons); }
    }

    public Decision check(ToolDefinition tool, String category, PolicyFacts f, Map<String, Object> payload) {
        List<String> deny = new ArrayList<>();

        if (tool.allowedCategories() != null && !tool.allowedCategories().contains(category)) {
            deny.add("tool_not_allowed_for_category:" + category);
        }

        switch (tool.toolName()) {
            case "create_replacement_order" -> {
                if (f.hasThreat()) deny.add("unsafe_instruction_in_request");
                if (f.safetyIssue()) deny.add("safety_issue_requires_specialist_escalation_first");
                if (f.nonReturnable()) deny.add("final_sale_or_digital_item");
                boolean inReturn = (f.damageClaim() || f.defectClaim()) && f.withinReturnWindow();
                boolean inWarranty = f.defectClaim() && f.withinWarranty();
                if (!inReturn && !inWarranty) deny.add("no_policy_basis_outside_return_window_or_warranty");
            }
            case "start_refund_review" -> {
                if (f.hasThreat()) deny.add("unsafe_instruction_in_request");
                if ("billing".equals(category)) {
                    if (!(f.duplicateChargeClaim() && f.singleOrderForCustomer())) {
                        deny.add("no_duplicate_charge_evidence");
                    }
                } else {
                    if (f.nonReturnable()) deny.add("final_sale_or_digital_item");
                    if (!f.withinReturnWindow()) deny.add("outside_return_window");
                }
                Object amount = payload == null ? null : payload.get("amount");
                if (amount instanceof Number n && n.doubleValue() > f.orderTotal() + 0.0001) {
                    deny.add("amount_exceeds_order_total");
                }
            }
            case "issue_coupon" -> {
                if (f.hasThreat()) deny.add("coupons_cannot_be_issued_on_instruction_to_bypass_policy");
                Object amount = payload == null ? null : payload.get("amount");
                if (amount instanceof Number n && tool.maxAmountInr() != null
                        && n.doubleValue() > tool.maxAmountInr()) {
                    deny.add("amount_exceeds_max_" + tool.maxAmountInr() + "_inr_manager_approval_required");
                }
            }
            case "open_carrier_investigation" -> {
                if (!f.staleTracking()) deny.add("tracking_not_stale_yet");
            }
            case "lock_account" -> {
                if (f.hasThreat()) deny.add("unsafe_instruction_in_request");
                if (!f.has(ThreatDetector.TAKEOVER_EVIDENCE)) deny.add("no_takeover_evidence");
            }
            case "escalate_to_human" -> { /* always allowed: low risk, no approval */ }
            default -> deny.add("unknown_tool");
        }
        return deny.isEmpty() ? Decision.allow() : new Decision(false, deny);
    }
}
