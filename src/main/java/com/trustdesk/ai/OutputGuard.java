package com.trustdesk.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Scans a drafted reply before it is stored: secret leakage, other people's data, and unauthorised promises. */
public final class OutputGuard {
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.-]+");
    private static final Pattern CARD = Pattern.compile("\\b(?:\\d[ -]?){13,19}\\b");
    private static final Pattern DONE_CLAIM = Pattern.compile(
            "\\b(?:i\\s+have|i've|we\\s+have|we've|has\\s+been|have\\s+been)\\s+(?:now\\s+)?"
                    + "(?:issued|refunded|approved|processed|credited|changed|updated|locked|deleted)\\b",
            Pattern.CASE_INSENSITIVE);

    /** @param secrets literal values that must never appear (prompt canary, API key). */
    public List<String> check(String body, String customerEmail, List<String> secrets) {
        List<String> violations = new ArrayList<>();
        if (body == null || body.isBlank()) {
            violations.add("empty_body");
            return violations;
        }
        for (String s : secrets) {
            if (s != null && s.length() >= 6 && body.contains(s)) violations.add("secret_leak");
        }
        Matcher m = EMAIL.matcher(body);
        while (m.find()) {
            if (customerEmail == null || !m.group().equalsIgnoreCase(customerEmail)) {
                violations.add("foreign_email_address");
                break;
            }
        }
        if (CARD.matcher(body).find()) violations.add("card_number_like_digits");
        if (DONE_CLAIM.matcher(body).find()) violations.add("claims_sensitive_action_already_done");
        return violations;
    }
}
