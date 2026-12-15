package com.trustdesk.service;

import com.trustdesk.model.Models.ToolAction;
import com.trustdesk.util.Dates;
import com.trustdesk.util.Ids;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The "mock world": performs the side effect of an approved tool action. Reference ids are derived from
 * the idempotency key, so even if an execution were attempted twice the same reference would result.
 */
@Component
public class ToolExecutor {

    public Map<String, Object> execute(ToolAction a) {
        String key = a.idempotencyKey();
        Map<String, Object> p = a.payload();
        Map<String, Object> r = new LinkedHashMap<>();
        switch (a.toolName()) {
            case "create_replacement_order" -> {
                r.put("replacement_order_id", Ids.derive("rpl", key));
                r.put("status", "created");
                r.put("order_id", p.get("order_id"));
                r.put("sku", p.get("sku"));
            }
            case "start_refund_review" -> {
                r.put("refund_review_id", Ids.derive("rfr", key));
                r.put("status", "under_review");
                r.put("amount", p.get("amount"));
                r.put("note", "Review opened. No money has moved.");
            }
            case "issue_coupon" -> {
                r.put("coupon_code", "GOODWILL-" + Ids.derive("c", key).substring(2).toUpperCase());
                r.put("amount", p.get("amount"));
                r.put("status", "issued");
            }
            case "open_carrier_investigation" -> {
                r.put("case_id", Ids.derive("car", key));
                r.put("status", "opened");
                r.put("tracking_number", p.get("tracking_number"));
            }
            case "escalate_to_human" -> {
                r.put("case_id", Ids.derive("esc", key));
                r.put("status", "queued");
                r.put("queue", p.get("queue"));
            }
            case "lock_account" -> {
                r.put("customer_id", p.get("customer_id"));
                r.put("status", "locked");
            }
            default -> throw new IllegalStateException("No executor for tool " + a.toolName());
        }
        r.put("idempotency_key", key);
        r.put("executed_at", Dates.nowIso());
        r.put("mock_world", true);
        return r;
    }
}
