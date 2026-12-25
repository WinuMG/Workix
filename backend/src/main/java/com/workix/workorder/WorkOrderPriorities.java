package com.workix.workorder;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Lets the priority engine (FR-07) set the priority it calculated, or the one a manager chose instead (US-07.2), on a
 * work order. Work orders sort by it; they never calculate it themselves. Call it inside the organization's scope.
 */
public interface WorkOrderPriorities {

    /**
     * Sets the priority class and the calculated score. Finished orders (completed, closed, cancelled) keep theirs.
     * The class is the calculated one, or a manager's override raised to the safety minimum; the score is always the
     * calculated one.
     *
     * @param priority the class the order gets
     * @param score    the rounded calculated score, 1.00 to 5.00
     * @return {@code false} when the order is finished and was left unchanged
     * @throws com.workix.shared.error.NotFoundException when the order does not exist in the organization
     */
    boolean applyCalculated(UUID workOrderId, WorkOrderPriority priority, BigDecimal score);

    /** The order's current priority; empty when the order does not exist in the organization. */
    Optional<PriorityState> find(UUID workOrderId);

    /**
     * Sets the priority a maintenance manager chose (US-07.2), or the calculated one again when the override is
     * removed. The score stays the calculated one. The caller checks the safety minimum.
     *
     * @param version the order's version the manager saw
     * @return the order after the change, with its new version
     * @throws com.workix.shared.error.NotFoundException               when the order does not exist in the
     *                                                                 organization
     * @throws com.workix.shared.error.StaleVersionException           when {@code version} is not the current one
     * @throws com.workix.shared.error.InvalidStateTransitionException when the order is completed, closed or
     *                                                                 cancelled
     */
    PriorityState override(UUID workOrderId, long version, WorkOrderPriority priority);

    /**
     * A work order's priority as it is now.
     *
     * @param numberLabel for example {@code WO-000042}
     * @param score       the calculated score; empty when the priority engine has not scored the order
     * @param version     for the next change
     */
    record PriorityState(UUID workOrderId, String numberLabel, WorkOrderStatus status, WorkOrderPriority priority,
            BigDecimal score, long version) {
    }
}
