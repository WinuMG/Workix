package com.workix.workorder;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Preventive work orders that should have been done by now (FR-03), for the overdue notifications (US-11.1) and the
 * management dashboard (US-12.2). Call it inside the organization's scope.
 */
public interface OverdueMaintenance {

    /**
     * The overdue preventive orders, longest overdue first: the due date plus the grace period lies before
     * {@code today} and the work is not completed.
     *
     * @param today           the current day in the factory's time zone
     * @param gracePeriodDays how many days after the due date an order is still on time
     */
    List<OverdueOrder> preventive(LocalDate today, int gracePeriodDays);

    /**
     * @param numberLabel      for example {@code WO-000042}
     * @param leadTechnicianId {@code null} while nobody is assigned
     */
    record OverdueOrder(UUID id, String numberLabel, String title, UUID equipmentId, WorkOrderPriority priority,
            LocalDate dueDate, UUID leadTechnicianId) {
    }
}
