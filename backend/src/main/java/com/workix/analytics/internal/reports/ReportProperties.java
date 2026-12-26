package com.workix.analytics.internal.reports;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings under {@code workix.reports} (US-12.4).
 *
 * @param synchronousRowLimit a report with more rows than this is only made in the background
 * @param maxPending          how many exports one user can be waiting for at a time
 * @param retention           a finished export and its file are deleted after this long
 * @param giveUpAfter         an export that is still not finished by then counts as failed. Longer than the event
 *                            registry keeps re-sending the request, so it does not overtake a retry
 */
@ConfigurationProperties("workix.reports")
public record ReportProperties(
        @DefaultValue("50000") long synchronousRowLimit,
        @DefaultValue("5") int maxPending,
        @DefaultValue("7d") Duration retention,
        @DefaultValue("2h") Duration giveUpAfter) {

    public ReportProperties {
        if (synchronousRowLimit < 0 || maxPending < 1) {
            throw new IllegalArgumentException(
                    "workix.reports.synchronous-row-limit must not be negative and max-pending must be at least 1");
        }
        if (!retention.isPositive() || !giveUpAfter.isPositive()) {
            throw new IllegalArgumentException("workix.reports.retention and give-up-after must be positive");
        }
    }
}
