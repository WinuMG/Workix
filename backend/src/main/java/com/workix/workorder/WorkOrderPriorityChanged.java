package com.workix.workorder;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A manager changed the priority of a work order by editing its plan. Only orders the priority engine has not scored
 * can be changed this way; calculated priorities are announced with the engine's {@code PriorityUpdated}. The
 * notification module alerts on orders that become Critical (FR-11).
 *
 * @param changedBy the user who changed it
 */
public record WorkOrderPriorityChanged(UUID eventId, UUID organizationId, UUID workOrderId,
        WorkOrderPriority previousPriority, WorkOrderPriority priority, UUID changedBy)
        implements OrganizationScopedEvent {
}
