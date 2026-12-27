package com.workix.maintenance;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Preventive maintenance of the current organization that was not done in time, for the recommendation rule PM_OVERDUE
 * (US-13.1). Only active schedules count: a paused one plans no work.
 */
public interface OverdueSchedules {

    /**
     * Schedules whose due date plus grace period passed more than {@code days} days ago, longest overdue first.
     *
     * @param today in the factory's time zone
     */
    List<OverdueSchedule> overdueBy(LocalDate today, int days);

    /** Like {@link #overdueBy(LocalDate, int)}, for one piece of equipment. */
    List<OverdueSchedule> overdueBy(LocalDate today, int days, UUID equipmentId);

    /**
     * The work order of the schedule's current cycle, which is created now when there is none (the last one was
     * cancelled, or it could not be created). Never a second one: the schedule is locked meanwhile. Needs a
     * transaction.
     *
     * @return the work order's id; empty when the schedule does not exist, is paused or its equipment is retired
     */
    Optional<UUID> ensureWorkOrder(UUID scheduleId, LocalDate today);

    /**
     * @param dueDate     when the work was due
     * @param daysOverdue since the due date and the grace period
     * @param workOrderId the current cycle's work order; empty when it has none
     */
    record OverdueSchedule(UUID scheduleId, UUID equipmentId, String title, LocalDate dueDate, long daysOverdue,
            UUID workOrderId) {
    }
}
