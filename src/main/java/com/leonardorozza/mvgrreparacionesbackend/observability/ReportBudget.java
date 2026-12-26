package com.leonardorozza.mvgrreparacionesbackend.observability;

import java.util.HashMap;
import java.util.Map;

/**
 * How many failures may leave per hour. The Sentry plan counts every event of the month, and a fallen database would use them
 * up in minutes. What is left out is still in the log, so Sentry says that something fails, not how many times it did.
 */
final class ReportBudget {

    static final int PER_FAILURE = 5;
    static final int PER_HOUR = 30;
    private static final long HOUR_MS = 3_600_000;

    /** Never grows past {@link #PER_HOUR} entries. */
    private final Map<String, Integer> sent = new HashMap<>();
    private long startedAt;
    private int total;

    synchronized boolean allows(String failure, long nowMs) {
        if (nowMs - startedAt >= HOUR_MS) {
            sent.clear();
            total = 0;
            startedAt = nowMs;
        }
        if (total >= PER_HOUR || sent.getOrDefault(failure, 0) >= PER_FAILURE) return false;
        sent.merge(failure, 1, Integer::sum);
        total++;
        return true;
    }
}
