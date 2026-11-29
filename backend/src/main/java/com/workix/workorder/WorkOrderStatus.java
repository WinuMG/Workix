package com.workix.workorder;

import java.util.Set;

/**
 * Where a work order is in its lifecycle (FR-04, figure 1): OPEN, ASSIGNED, IN_PROGRESS (and back from ON_HOLD),
 * COMPLETED and CLOSED, or CANCELLED from OPEN, ASSIGNED or ON_HOLD. Every change is an explicit action and is kept
 * in the status history.
 */
public enum WorkOrderStatus {

    /** Created, nobody assigned yet. */
    OPEN,
    /** A lead technician is set. */
    ASSIGNED,
    IN_PROGRESS,
    ON_HOLD,
    /** Work done, waiting for the maintenance manager to verify it. */
    COMPLETED,
    /** Verified and closed. Final. */
    CLOSED,
    /** Final. */
    CANCELLED;

    /** The statuses in which the work is still to be done (specification 10.3: "open" orders). */
    public static final Set<WorkOrderStatus> UNFINISHED = Set.of(OPEN, ASSIGNED, IN_PROGRESS, ON_HOLD);

    public boolean isUnfinished() {
        return UNFINISHED.contains(this);
    }
}
