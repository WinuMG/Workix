package com.workix.failureanalysis;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Read access to the current organization's corrective and preventive actions for the CAPA status report (US-12.3).
 * The caller checks {@code REPORT_VIEW}, which covers every investigation. Call it inside the organization's scope.
 */
public interface CapaRecords {

    long count(CapaQuery query);

    /** By due date. */
    List<CapaRecord> find(CapaQuery query);

    /**
     * @param dueFrom     first due date; {@code null} for no limit
     * @param dueTo       last due date; {@code null} for no limit
     * @param equipmentId {@code null} for all equipment
     * @param status      {@code null} for every status
     */
    record CapaQuery(LocalDate dueFrom, LocalDate dueTo, UUID equipmentId, CapaActionStatus status) {
    }

    /**
     * @param investigationLabel for example {@code INV-000003}
     * @param ineffectiveCount   how often verification found that the action did not work
     */
    record CapaRecord(UUID id, String investigationLabel, InvestigationStatus investigationStatus, UUID equipmentId,
            CapaActionType type, String description, UUID ownerId, LocalDate dueDate, CapaActionStatus status,
            Instant startedAt, Instant doneAt, Instant verifiedAt, int ineffectiveCount) {

        /** Past its due date and not done. */
        public boolean isOverdue(LocalDate today) {
            return !status.isDone() && dueDate.isBefore(today);
        }
    }
}
