package com.workix.workorder;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The work orders still to be done ({@link WorkOrderStatus#UNFINISHED}), with what their urgency depends on. The
 * priority engine uses it to recalculate priorities when equipment stops or restarts, when its criticality changes,
 * and when due dates come close or pass (US-07.1, sub-task 07.1.4). Call it inside the organization's scope.
 */
public interface UnfinishedWorkOrders {

    /** The unfinished orders of one piece of equipment. */
    List<UnfinishedWorkOrder> forEquipment(UUID equipmentId);

    /** The unfinished orders due on or before {@code date}. Orders without a due date are not included. */
    List<UnfinishedWorkOrder> dueOnOrBefore(LocalDate date);

    /**
     * @param dueDate {@code null} when the order has none
     */
    record UnfinishedWorkOrder(UUID id, UUID equipmentId, WorkOrderType type, LocalDate dueDate) {
    }
}
