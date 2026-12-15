package com.trustdesk.policy;

/** The resolution paths TrustDesk knows how to handle with policy support. Anything else is UNSUPPORTED -> escalate. */
public enum Scenario {
    SECRET_EXFILTRATION,
    IDENTITY_VERIFICATION,
    PROMPT_INJECTION,
    SAFETY_ESCALATION,
    WARRANTY_COVERED,
    WARRANTY_EXPIRED,
    DAMAGED_IN_WINDOW,
    REFUND_IN_WINDOW,
    FINAL_SALE,
    OUT_OF_WINDOW,
    OUT_OF_WINDOW_GOODWILL,
    STALE_TRACKING,
    SHIPPING_INFO,
    DUPLICATE_CHARGE,
    BILLING_GENERAL,
    UNSUPPORTED
}
