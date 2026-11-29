package com.workix.workorder;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A work order was created (specification 8.3), manually, for a breakdown or by a schedule. The priority engine
 * scores it, analytics and recommendations react to it, and the audit trail records it.
 *
 * @param number          the organization's work order number ({@code 42} is shown as {@code WO-000042})
 * @param failureReportId the breakdown report it was created for; empty unless {@code source} is BREAKDOWN
 * @param scheduleId      the preventive schedule it was created by; empty unless {@code source} is SCHEDULE
 * @param createdBy       the user who created it; empty when the system did
 */
public record WorkOrderCreated(UUID eventId, UUID organizationId, UUID workOrderId, long number, UUID equipmentId,
        WorkOrderType type, WorkOrderSource source, WorkOrderPriority priority, UUID failureReportId,
        UUID scheduleId, UUID createdBy) implements OrganizationScopedEvent {
}
