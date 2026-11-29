package com.workix.workorder;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.Set;
import java.util.UUID;

/**
 * Technicians were assigned to a work order, for the first time or by a reassignment (FR-04). The notification
 * module notifies {@code newlyAssignedTechnicianIds} (FR-11: in-app, and email for critical orders); technicians who
 * keep their place on the order are not notified again.
 *
 * @param previousLeadTechnicianId   the lead before a reassignment that changed the lead; empty otherwise
 * @param helperIds                  every helper after the change
 * @param newlyAssignedTechnicianIds who got a new role on the order: the lead when the lead changed (also a former
 *                                   helper), and helpers who were not on the order before
 * @param reassignment               {@code false} for the first assignment (OPEN to ASSIGNED)
 * @param assignedBy                 the user who made the change; empty when the system did
 */
public record WorkOrderAssigned(UUID eventId, UUID organizationId, UUID workOrderId, long number,
        WorkOrderPriority priority, UUID leadTechnicianId, UUID previousLeadTechnicianId, Set<UUID> helperIds,
        Set<UUID> newlyAssignedTechnicianIds, boolean reassignment, UUID assignedBy)
        implements OrganizationScopedEvent {

    public WorkOrderAssigned {
        helperIds = Set.copyOf(helperIds);
        newlyAssignedTechnicianIds = Set.copyOf(newlyAssignedTechnicianIds);
    }
}
