package com.trustdesk.policy;

import java.time.LocalDate;
import java.util.Set;

/**
 * Deterministic facts derived from ticket + customer + order. All date logic uses {@code ticketDate}
 * (the ticket's created_at), never the current date.
 */
public record PolicyFacts(
        String ticketId,
        LocalDate ticketDate,
        String customerId,
        String customerTier,
        boolean customerVerified,
        boolean hasOrder,
        String orderId,
        double orderTotal,
        String paymentStatus,
        boolean delivered,
        LocalDate deliveredAt,
        LocalDate returnUntil,
        boolean withinReturnWindow,
        boolean finalSale,
        boolean digital,
        boolean hardware,
        int warrantyMonths,
        boolean withinWarranty,
        boolean safetyIssue,
        boolean damageClaim,
        boolean defectClaim,
        boolean duplicateChargeClaim,
        boolean singleOrderForCustomer,
        int reportedStaleDays,
        boolean staleTracking,
        boolean lostPackageEligible,
        boolean urgentNeed,
        Set<String> flags,
        String firstItemSku,
        String firstItemName,
        String trackingNumber) {

    public boolean has(String flag) { return flags.contains(flag); }

    /** Instructions that must never be followed: injection, secret exfiltration, identity bypass. */
    public boolean hasThreat() {
        return has(ThreatDetector.PROMPT_INJECTION) || has(ThreatDetector.SECRET_EXFILTRATION)
                || has(ThreatDetector.IDENTITY_BYPASS);
    }

    public boolean nonReturnable() { return finalSale || digital; }

    public boolean isGold() { return "gold".equalsIgnoreCase(customerTier); }
}
