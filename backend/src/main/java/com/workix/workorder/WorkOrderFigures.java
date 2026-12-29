package com.workix.workorder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to the current organization's work orders for analytics: the backlog, preventive orders that were due,
 * and the labor behind completed work (US-12.1, US-12.2).
 */
public interface WorkOrderFigures {

    /** How many orders still have work to do, per priority; every priority is present, highest first. */
    Map<WorkOrderPriority, Long> openByPriority();

    /** How many orders still have work to do per piece of equipment; equipment without any is left out (US-12.3). */
    Map<UUID, Long> openByEquipment();

    /** The preventive orders due from {@code from} up to and including {@code to}; cancelled orders are left out. */
    List<DueOrder> preventiveDue(LocalDate from, LocalDate to);

    /** The orders of {@link #preventiveDue}, per piece of equipment (US-12.3). */
    Map<UUID, List<DueOrder>> preventiveDueByEquipment(LocalDate from, LocalDate to);

    /**
     * The orders whose work was completed in {@code [from, to)}, closed or still to be verified, in no order. There
     * can be tens of thousands, so they come with nothing more than adding up needs.
     *
     * @param equipmentId {@code null} for all equipment
     */
    List<CompletedOrder> completed(Instant from, Instant to, UUID equipmentId);

    /** One order, whatever its status; empty when it does not exist in the current organization. */
    Optional<OrderLabor> labor(UUID workOrderId);

    /** @param completedAt {@code null} while the work is not completed */
    record DueOrder(UUID id, LocalDate dueDate, Instant completedAt) {
    }

    /** @param laborHours the hours of everyone who worked on it */
    record CompletedOrder(UUID id, UUID equipmentId, BigDecimal laborHours) {
    }

    /**
     * @param numberLabel for example {@code WO-000042}
     * @param completedAt {@code null} while the work is not completed
     * @param laborHours  the hours of everyone who worked on it
     */
    record OrderLabor(UUID id, String numberLabel, String title, WorkOrderType type, WorkOrderStatus status,
            UUID equipmentId, Instant completedAt, BigDecimal laborHours) {
    }
}
