package com.workix.failureanalysis;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read access to the current organization's recorded downtime for other modules, for example analytics
 * (specification 8.2: a module never reads another module's tables).
 */
public interface DowntimeRecords {

    /**
     * The downtime events that overlap {@code [from, to)}, with their full periods: the caller clips them.
     *
     * @param equipmentId only this equipment; {@code null} for all
     */
    List<DowntimeRecord> overlapping(Instant from, Instant to, UUID equipmentId);

    /**
     * @param endedAt         empty while the equipment is still down
     * @param failureCategory of the breakdown report the event is linked to; empty when there is none
     */
    record DowntimeRecord(UUID id, UUID equipmentId, Instant startedAt, Instant endedAt, DowntimeReason reason,
            FailureCategory failureCategory) {

        public boolean planned() {
            return reason.planned();
        }
    }
}
