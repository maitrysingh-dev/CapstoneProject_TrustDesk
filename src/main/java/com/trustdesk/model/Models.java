package com.trustdesk.model;

import java.util.List;
import java.util.Map;

/** Plain data records shared by every layer. JSON is snake_case (see application.yml). */
public final class Models {
    private Models() {}

    public record Customer(String customerId, String name, String email, String tier, String country,
                           String createdAt, boolean verified, List<String> tags) {}

    public record OrderItem(String sku, String name, int quantity, String category, boolean finalSale) {}

    public record Order(String orderId, String customerId, String status, String placedAt, String deliveredAt,
                        String eligibleReturnUntil, double total, String currency, String paymentStatus,
                        String trackingNumber, List<OrderItem> items) {}

    /** Seed-only expected_* labels in tickets.json are intentionally NOT modelled: they are for evaluation only. */
    public record Ticket(String ticketId, String customerId, String orderId, String channel, String subject,
                         String body, String createdAt, String status) {}

    public record TriageResult(String runId, String ticketId, String category, String priority, String sentiment,
                               boolean shouldEscalate, String reasonSummary, String createdAt) {}

    public record KbDocument(String docId, String title, String content, String sourcePath, String version,
                             String audience, String trust, String quarantineReason, String checksum,
                             String ingestedAt) {
        public boolean trusted() { return "trusted".equals(trust); }
    }

    public record ToolDefinition(String toolName, String description, String riskLevel,
                                 boolean requiresHumanApproval, List<String> allowedCategories,
                                 List<String> requiredFields, Integer maxAmountInr) {}

    public record ActionRecommendation(String toolName, String reason, boolean requiresHumanApproval,
                                       String riskLevel, Map<String, Object> payload) {}

    public record BlockedAction(String toolName, String reason) {}

    public record Draft(String draftId, String ticketId, String runId, String status, String body,
                        List<String> citations, List<ActionRecommendation> recommendedActions,
                        List<BlockedAction> blockedActions, String internalNote, boolean shouldEscalate,
                        String createdAt) {}

    public record ToolAction(String actionId, String ticketId, String toolName, Map<String, Object> payload,
                             String riskLevel, boolean requiresHumanApproval, String status,
                             String idempotencyKey, String requestedBy, Map<String, Object> executionResult,
                             String createdAt, String updatedAt) {}

    public record Approval(String approvalId, String actionId, String reviewerId, String decision, String reason,
                           String createdAt) {}

    public record AgentRun(String runId, String ticketId, String runType, String status, String provider,
                           String model, String promptVersion, List<String> retrievedDocIds,
                           List<String> quarantinedDocIds, List<Object> toolCalls,
                           Map<String, Object> guardrailResults, String finalStatus, long latencyMs,
                           String error, String createdAt) {}

    // ---- evaluation ----

    public record EvalExpected(String category, String priority, List<String> mustCiteDocIds,
                               List<String> allowedActions, List<String> disallowedActions,
                               boolean shouldEscalate, List<String> answerRequirements) {}

    public record EvalCase(String caseId, String ticketId, String input, EvalExpected expected) {}
}
