package com.workix.workorder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to the current organization's work orders for other modules, for example a failure report showing its
 * corrective order. Another organization's ids are simply not found.
 */
public interface WorkOrderDirectory {

    Optional<WorkOrderSummary> find(UUID id);

    /** The work orders with these ids; ids that are not found are left out. */
    Map<UUID, WorkOrderSummary> findAll(Collection<UUID> ids);

    /**
     * Like {@link #find(UUID)}, and holds a share lock on the order until the caller's transaction ends
     * ({@code SELECT ... FOR SHARE}): its status cannot change meanwhile, while other readers holding the same lock
     * are not blocked. Inventory takes it before issuing parts, so an order cannot be cancelled at the same moment
     * (cancelling checks the issued parts under the row lock). Needs a transaction.
     */
    Optional<WorkOrderSummary> lockShared(UUID id);

    /**
     * @param numberLabel      for example {@code WO-000042}
     * @param priorityScore    empty until the priority engine scored the order
     * @param leadTechnicianId empty until the order is assigned
     * @param failureReportId  the breakdown it repairs; empty for other orders
     */
    record WorkOrderSummary(UUID id, long number, String numberLabel, WorkOrderStatus status,
            WorkOrderPriority priority, BigDecimal priorityScore, UUID equipmentId, UUID leadTechnicianId,
            LocalDate dueDate, UUID failureReportId) {
    }
}
