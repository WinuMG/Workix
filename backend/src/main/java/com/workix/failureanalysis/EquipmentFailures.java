package com.workix.failureanalysis;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read access to the breakdown reports of the current organization's equipment for the evidence and the review of
 * recommendations (US-13.3, US-13.4). Another organization's ids are simply not found.
 */
public interface EquipmentFailures {

    /** The equipment's breakdowns with a failure time in {@code [from, to)}, newest first. */
    List<FailureSummary> between(UUID equipmentId, Instant from, Instant to);

    /** The reports with these ids; ids that are not found are left out. */
    Map<UUID, FailureSummary> findAll(Collection<UUID> failureReportIds);

    /** @param numberLabel for example {@code FR-000042} */
    record FailureSummary(UUID id, String numberLabel, FailureCategory category, Instant failedAt,
            boolean equipmentStopped) {
    }
}
