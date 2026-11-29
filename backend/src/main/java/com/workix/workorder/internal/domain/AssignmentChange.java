package com.workix.workorder.internal.domain;

import com.workix.workorder.WorkOrderStatus;

import java.util.Set;
import java.util.UUID;

/**
 * What an assignment or reassignment changed on a work order, for the status history's event and notifications.
 *
 * @param changed                  {@code false} when the request named the technicians the order already has
 * @param reassignment             {@code false} for the first assignment (OPEN to ASSIGNED)
 * @param previousStatus           the status before the change
 * @param previousLeadTechnicianId the lead before a reassignment that changed the lead; {@code null} otherwise
 * @param helperIds                every helper after the change
 * @param newlyAssigned            who got a new role on the order: the lead when the lead changed, and helpers who
 *                                 were not on the order before. They are the ones to notify.
 */
public record AssignmentChange(boolean changed, boolean reassignment, WorkOrderStatus previousStatus,
        UUID previousLeadTechnicianId, Set<UUID> helperIds, Set<UUID> newlyAssigned) {

    public AssignmentChange {
        helperIds = Set.copyOf(helperIds);
        newlyAssigned = Set.copyOf(newlyAssigned);
    }

    static AssignmentChange none(WorkOrderStatus status, Set<UUID> helperIds) {
        return new AssignmentChange(false, true, status, null, helperIds, Set.of());
    }
}
