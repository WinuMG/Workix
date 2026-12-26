package com.workix.maintenance;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A preventive maintenance schedule was created, changed, paused or resumed, or its work was done and the next due
 * date was calculated (US-08.1, US-08.2). The audit trail records it.
 *
 * @param previousDueDate the next due date before the change; empty for a new schedule
 * @param nextDueDate     the next due date after the change
 * @param workOrderId     the work order whose completion advanced the schedule; empty otherwise
 * @param changedBy       empty when the system made the change
 */
public record MaintenanceScheduleChanged(UUID eventId, UUID organizationId, UUID scheduleId, UUID equipmentId,
        String title, Change change, LocalDate previousDueDate, LocalDate nextDueDate, UUID workOrderId,
        UUID changedBy) implements OrganizationScopedEvent {

    public enum Change {
        CREATED,
        UPDATED,
        PAUSED,
        RESUMED,
        /** The schedule's work order was closed and the next due date calculated. */
        COMPLETED
    }
}
