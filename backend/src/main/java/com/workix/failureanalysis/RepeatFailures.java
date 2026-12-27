package com.workix.failureanalysis;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Repeat failures (US-10.1) that are not solved yet, for the recommendation rule REPEAT_FAILURE (US-13.1): kinds of
 * failure that happened on the same equipment as often as the organization's settings allow within the window, unless a
 * completed investigation already covers every one of them.
 */
public interface RepeatFailures {

    /** The equipment with at least one unsolved repeat failure now. */
    Set<UUID> equipmentIds();

    /** The unsolved repeat failures of one piece of equipment, one per category. */
    List<RepeatFailure> of(UUID equipmentId);

    /**
     * The investigation of this repeat failure: the one being worked on, or a new one when there is none. Needs a
     * transaction.
     *
     * @param openedBy who asked for it
     * @return the investigation's id; empty when the failure is no longer an unsolved repeat failure
     */
    Optional<UUID> ensureInvestigation(UUID equipmentId, FailureCategory category, UUID openedBy);

    /**
     * @param failures        the failures in the window, oldest first
     * @param threshold       how many make a repeat failure
     * @param investigationId the investigation being worked on; empty when there is none
     */
    record RepeatFailure(UUID equipmentId, FailureCategory category, List<Failure> failures, int threshold,
            int windowDays, UUID investigationId) {

        public RepeatFailure {
            failures = List.copyOf(failures);
        }
    }

    /** @param numberLabel for example {@code FR-000042} */
    record Failure(UUID id, String numberLabel, Instant failedAt) {
    }
}
