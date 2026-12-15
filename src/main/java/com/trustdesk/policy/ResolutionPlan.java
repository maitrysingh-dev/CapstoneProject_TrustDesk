package com.trustdesk.policy;

import java.util.List;
import java.util.Map;

/**
 * What policy says should happen for a ticket: which KB docs support the answer, whether to escalate,
 * the priority, and which tool actions are CANDIDATES (each is still checked by {@link PolicyEngine}).
 */
public record ResolutionPlan(
        Scenario scenario,
        List<String> docIds,
        boolean escalate,
        String queue,
        String defaultPriority,
        String minPriority,
        List<Candidate> candidates,
        String reasonSummary) {

    public record Candidate(String toolName, String reason, Map<String, Object> payload) {}
}
