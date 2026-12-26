package com.workix.priority;

import com.workix.shared.tenant.OrganizationScopedEvent;
import com.workix.workorder.WorkOrderPriority;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A maintenance manager overrode a work order's calculated priority, or removed the override (US-07.2). The audit
 * trail records it with the reason.
 *
 * @param overrideId         the stored override
 * @param previousPriority   the order's priority before the change
 * @param priority           the order's priority after the change
 * @param calculatedPriority what the priority engine calculated, which applies again when the override is removed
 * @param score              the calculated score, kept next to the override
 * @param removed            {@code true} when the override was removed rather than set
 * @param reason             why; empty only when an override was removed without one
 */
public record PriorityOverridden(UUID eventId, UUID organizationId, UUID workOrderId, UUID overrideId,
        WorkOrderPriority previousPriority, WorkOrderPriority priority, WorkOrderPriority calculatedPriority,
        BigDecimal score, boolean removed, String reason, UUID overriddenBy) implements OrganizationScopedEvent {
}
