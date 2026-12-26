package com.workix.equipment;

import com.workix.equipment.EquipmentHistorySource.Entry;
import com.workix.equipment.EquipmentHistorySource.Kind;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What happened to the current organization's equipment in a period, for the equipment history report (US-12.3): the
 * records of the history page (US-04.2), but of many machines at once. It does not look at who is asking, because a
 * large report is made in the background; the caller checks {@code REPORT_VIEW}, which covers full reports
 * (access matrix 5.2). Call it inside the organization's scope.
 */
public interface EquipmentHistoryRecords {

    /** @param equipmentId {@code null} for all equipment */
    long count(Instant from, Instant to, UUID equipmentId);

    /**
     * The records of {@code [from, to)}, oldest first. They are all in memory, so ask for a long period in parts.
     *
     * @param equipmentId {@code null} for all equipment
     */
    List<HistoryRecord> between(Instant from, Instant to, UUID equipmentId);

    record HistoryRecord(UUID equipmentId, Kind kind, Entry entry) {
    }
}
