package com.workix.priority;

import com.workix.shared.tenant.OrganizationScopedEvent;
import com.workix.workorder.WorkOrderPriority;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A work order's priority was calculated (specification 8.3). Notifications alert on Critical orders and the audit
 * trail records it.
 *
 * @param previousPriority the priority of the previous calculation; empty for the first one
 * @param priority         the calculated priority; an order with an override (US-07.2) keeps the overridden class
 *                         (see {@link PriorityOverridden})
 * @param applied          {@code false} when the order was already finished and kept its priority
 */
public record PriorityUpdated(UUID eventId, UUID organizationId, UUID workOrderId, UUID assessmentId,
        WorkOrderPriority previousPriority, WorkOrderPriority priority, BigDecimal score, String algorithmVersion,
        boolean applied) implements OrganizationScopedEvent {
}
