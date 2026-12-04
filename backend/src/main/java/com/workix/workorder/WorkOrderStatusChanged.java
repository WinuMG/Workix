package com.workix.workorder;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * A work order moved to another status (specification 8.2). The audit trail records every transition (FR-04);
 * downtime closes when the order is completed, inventory releases reservations when it is cancelled.
 *
 * @param changedBy the user who changed it; empty when the system did
 * @param reason    why, when the transition takes one (hold, rejection, cancellation)
 * @param changedAt when the order changed status; downtime (US-06.2) closes at the time an order was completed.
 *                  Empty in events recorded before it was added
 */
public record WorkOrderStatusChanged(UUID eventId, UUID organizationId, UUID workOrderId,
        WorkOrderStatus previousStatus, WorkOrderStatus newStatus, UUID changedBy, String reason, Instant changedAt)
        implements OrganizationScopedEvent {
}
