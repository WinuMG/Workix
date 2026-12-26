package com.workix.equipment;

import com.workix.identity.Permission;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One kind of record in an equipment's history (US-04.2). The module that owns the records implements this as a bean
 * and equipment merges all of them, so equipment does not depend on work orders or failure analysis. Everything is
 * scoped to the current organization.
 */
public interface EquipmentHistorySource {

    Kind kind();

    /** What a user needs to see these records elsewhere; without it the history leaves them out. */
    Permission readPermission();

    /** How many records {@link #newest} can return: only those the current user may see. */
    long count(UUID equipmentId);

    /** The equipment's {@code limit} newest records the current user may see, by {@link Entry#at()}, newest first. */
    List<Entry> newest(UUID equipmentId, int limit);

    /**
     * How many records {@link #between} returns.
     *
     * @param equipmentId {@code null} for all equipment
     */
    long countBetween(Instant from, Instant to, UUID equipmentId);

    /**
     * The records with {@link Entry#at()} in {@code [from, to)}, in any order, whoever asks: for reports (US-12.3),
     * which can be made in the background without a current user. Whoever offers them checks the permission.
     *
     * @param equipmentId {@code null} for all equipment
     */
    List<EquipmentEntry> between(Instant from, Instant to, UUID equipmentId);

    /** A record together with the equipment it belongs to. */
    record EquipmentEntry(UUID equipmentId, Entry entry) {
    }

    /** In the order records of the same moment are listed. */
    enum Kind {
        WORK_ORDER,
        INVESTIGATION,
        DOWNTIME,
        BREAKDOWN
    }

    /**
     * One record of the history.
     *
     * @param reference what people call it, for example {@code WO-000042}; empty when it has no number
     * @param title     the work order's title, the symptoms, the downtime's notes or the root cause an investigation
     *                  found; may be empty
     * @param category  the kind's own classification: work order type, failure category or downtime reason
     * @param status    the kind's own status
     * @param at        when it happened: the breakdown, the start of the downtime, the start of the work (or when a
     *                  work order was created, until work starts), the opening of an investigation
     * @param until     when it was over; empty while it goes on and for records without a duration
     */
    record Entry(UUID id, String reference, String title, String category, String status, Instant at,
            Instant until) {

        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(category, "category");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(at, "at");
        }
    }
}
