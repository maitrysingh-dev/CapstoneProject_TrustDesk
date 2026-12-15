package com.trustdesk.ai;

import com.trustdesk.policy.ResolutionPlan;
import com.trustdesk.policy.ResolutionPlanner;

/**
 * Deterministic provider: rule-based classification plus templated replies. It is the default when no
 * API key is configured, the engine behind the automated tests, and the fallback when a hosted
 * model fails or times out.
 */
public final class MockAiProvider implements AiProvider {
    private final ResolutionPlanner planner;

    public MockAiProvider(ResolutionPlanner planner) { this.planner = planner; }

    @Override public String name() { return "mock"; }

    @Override public String model() { return "rule-based-v1"; }

    @Override
    public TriageOutput triage(AiContext ctx) {
        String category = RuleClassifier.category(ctx.ticket(), ctx.facts());
        ResolutionPlan plan = planner.plan(category, ctx.facts(), ctx.ticket());
        return new TriageOutput(category, plan.defaultPriority(), RuleClassifier.sentiment(ctx.ticket(), ctx.facts()),
                plan.escalate(), plan.reasonSummary());
    }

    @Override
    public String draft(AiContext ctx, ResolutionPlan plan) {
        return DraftTemplates.render(plan, ctx);
    }
}
