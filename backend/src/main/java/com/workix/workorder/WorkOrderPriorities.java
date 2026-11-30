package com.workix.workorder;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Lets the priority engine (FR-07) set the priority it calculated on a work order. Work orders sort by it; they never
 * calculate it themselves. Call it inside the organization's scope.
 */
public interface WorkOrderPriorities {

    /**
     * Sets the calculated priority class and score. Finished orders (completed, closed, cancelled) keep theirs.
     *
     * @param score the rounded score, 1.00 to 5.00
     * @return {@code false} when the order is finished and was left unchanged
     * @throws com.workix.shared.error.NotFoundException when the order does not exist in the organization
     */
    boolean applyCalculated(UUID workOrderId, WorkOrderPriority priority, BigDecimal score);
}
