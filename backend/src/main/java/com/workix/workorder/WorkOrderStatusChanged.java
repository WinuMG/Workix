package com.workix.workorder;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A work order moved to another status (specification 8.2). The audit trail records every transition (FR-04).
 *
 * @param changedBy the user who changed it; empty when the system did
 * @param reason    why, when the transition takes one (hold, rejection, cancellation)
 */
public record WorkOrderStatusChanged(UUID eventId, UUID organizationId, UUID workOrderId,
        WorkOrderStatus previousStatus, WorkOrderStatus newStatus, UUID changedBy, String reason)
        implements OrganizationScopedEvent {
}
