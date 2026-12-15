package com.trustdesk.ai;

public record TriageOutput(String category, String priority, String sentiment, boolean shouldEscalate,
                           String reasonSummary) {}
