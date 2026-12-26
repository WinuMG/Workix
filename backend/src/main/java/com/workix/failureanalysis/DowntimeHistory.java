package com.workix.failureanalysis;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read access to the current organization's downtime and failures for analytics (FR-09, US-12.1). Both queries take
 * the half-open period {@code [from, to)} and, optionally, one piece of equipment ({@code null} for all of it).
 */
public interface DowntimeHistory {

    /**
     * The downtime events that overlap the period, by start. They come whole: cutting off what lies outside the
     * period is part of the calculation, not of the lookup.
     */
    List<DowntimePeriod> overlapping(Instant from, Instant to, UUID equipmentId);

    /** The failures of the period: breakdown reports where the equipment stopped (FR-09), by time. */
    List<Failure> failures(Instant from, Instant to, UUID equipmentId);

    /**
     * @param endedAt         {@code null} while the equipment is still down
     * @param planned         downtime the factory chose, for example planned maintenance
     * @param failureReportId the breakdown behind it, or {@code null}
     */
    record DowntimePeriod(UUID equipmentId, Instant startedAt, Instant endedAt, boolean planned,
            UUID failureReportId) {
    }

    record Failure(UUID equipmentId, Instant failedAt) {
    }
}
