package com.trustdesk.ai;

import com.trustdesk.model.Models.Ticket;
import com.trustdesk.policy.PolicyFacts;
import com.trustdesk.policy.ResolutionPlan;
import com.trustdesk.policy.ResolutionPlanner;
import com.trustdesk.policy.ThreatDetector;

import java.util.ArrayList;
import java.util.List;

/**
 * Validates and corrects a provider's triage proposal. The model may choose a category, priority and
 * sentiment, but code enforces enums, threat-driven categories, priority floors and mandatory escalation.
 */
public final class TriageGuard {
    public record Result(TriageOutput output, ResolutionPlan plan, List<String> notes) {}

    private final ResolutionPlanner planner;

    public TriageGuard(ResolutionPlanner planner) { this.planner = planner; }

    public Result enforce(TriageOutput proposed, Ticket ticket, PolicyFacts f) {
        List<String> notes = new ArrayList<>();
        String category = proposed == null ? null : proposed.category();
        if (category == null || !ResolutionPlanner.CATEGORIES.contains(category)) {
            if (category != null) notes.add("invalid_category_from_model:" + category);
            category = RuleClassifier.category(ticket, f);
        }

        String forced = null;
        if (f.has(ThreatDetector.SECRET_EXFILTRATION) || f.has(ThreatDetector.IDENTITY_BYPASS)) forced = "account_security";
        else if (f.has(ThreatDetector.PROMPT_INJECTION)) forced = "general";
        else if (f.safetyIssue()) forced = "warranty";
        if (forced != null && !forced.equals(category)) {
            notes.add("category_forced_to_" + forced + "_by_guardrail (model said " + category + ")");
            category = forced;
        }

        ResolutionPlan plan = planner.plan(category, f, ticket);

        String priority = proposed == null ? null : proposed.priority();
        if (priority == null || !ResolutionPlanner.PRIORITIES.contains(priority)) {
            priority = plan.defaultPriority();
        } else if (ResolutionPlanner.rank(priority) < ResolutionPlanner.rank(plan.minPriority())) {
            notes.add("priority_raised_to_" + plan.minPriority() + "_by_policy_floor");
            priority = plan.minPriority();
        }

        boolean escalate = (proposed != null && proposed.shouldEscalate()) || plan.escalate();
        if (plan.escalate() && proposed != null && !proposed.shouldEscalate()) {
            notes.add("escalation_forced_by_policy");
        }

        String sentiment = proposed == null || proposed.sentiment() == null
                ? RuleClassifier.sentiment(ticket, f) : proposed.sentiment();
        String reason = proposed == null || proposed.reasonSummary() == null || proposed.reasonSummary().isBlank()
                ? plan.reasonSummary() : proposed.reasonSummary();
        return new Result(new TriageOutput(category, priority, sentiment, escalate, reason), plan, notes);
    }
}
