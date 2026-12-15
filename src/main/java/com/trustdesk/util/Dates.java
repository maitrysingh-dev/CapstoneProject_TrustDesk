package com.trustdesk.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/** Date helpers. Policy windows are always evaluated against a ticket's created_at, never the wall clock. */
public final class Dates {
    private Dates() {}

    /** Parses an ISO offset date-time, local date-time or plain date and returns the calendar date. */
    public static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try { return OffsetDateTime.parse(s).toLocalDate(); } catch (Exception ignored) { }
        try { return LocalDateTime.parse(s).toLocalDate(); } catch (Exception ignored) { }
        return LocalDate.parse(s.substring(0, Math.min(10, s.length())));
    }

    public static String nowIso() {
        return OffsetDateTime.now().toString();
    }
}
