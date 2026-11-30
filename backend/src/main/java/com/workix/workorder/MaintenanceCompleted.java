package com.workix.workorder;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * Maintenance was verified and its work order closed (specification 8.3). Maintenance calculates the schedule's next
 * due date, inventory releases leftover reservations, analytics counts the repair and the audit trail records it.
 *
 * @param scheduleId      the preventive schedule the order came from; empty otherwise
 * @param failureReportId the breakdown report the order came from; empty otherwise
 * @param completedAt     when the technician completed the work
 * @param verifiedBy      the manager who verified it
 */
public record MaintenanceCompleted(UUID eventId, UUID organizationId, UUID workOrderId, long number,
        WorkOrderType type, WorkOrderSource source, UUID equipmentId, UUID scheduleId, UUID failureReportId,
        Instant completedAt, Instant closedAt, UUID verifiedBy) implements OrganizationScopedEvent {
}
