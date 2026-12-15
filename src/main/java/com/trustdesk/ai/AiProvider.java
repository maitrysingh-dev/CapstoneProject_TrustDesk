package com.trustdesk.ai;

import com.trustdesk.policy.ResolutionPlan;

/**
 * Adapter in front of whichever model produces triage labels and reply wording. Implementations:
 * {@link MockAiProvider} (deterministic, used in tests/offline) and {@link OpenRouterProvider}.
 * Whatever a provider returns is treated as a PROPOSAL and passed through guardrails.
 */
public interface AiProvider {
    String name();

    String model();

    TriageOutput triage(AiContext ctx);

    /** Writes the customer-facing reply body for an already-decided plan. */
    String draft(AiContext ctx, ResolutionPlan plan);
}
