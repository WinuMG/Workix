package com.workix.maintenance.internal.domain;

import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;

import java.time.LocalDate;
import java.util.Objects;

/**
 * The date rules of preventive maintenance (FR-03), in the factory's calendar:
 * <ul>
 *   <li>next due date: FLOATING is the completion day plus the interval, FIXED the previous due date plus the
 *       interval;</li>
 *   <li>the work order is created lead-time days before the due date;</li>
 *   <li>it is overdue once the due date plus the grace period has passed and the work is not done.</li>
 * </ul>
 */
public final class DueDates {

    private DueDates() {
    }

    /**
     * @param previousDue the due date of the cycle that was just done
     * @param completedOn the day its work was completed
     */
    public static LocalDate next(DueBasis basis, int intervalValue, IntervalUnit unit, LocalDate previousDue,
            LocalDate completedOn) {
        Objects.requireNonNull(basis, "basis");
        Objects.requireNonNull(unit, "unit");
        if (intervalValue < 1) {
            throw new IllegalArgumentException("The interval must be at least 1, was " + intervalValue);
        }
        return switch (basis) {
            case FLOATING -> unit.add(Objects.requireNonNull(completedOn, "completedOn"), intervalValue);
            case FIXED -> unit.add(Objects.requireNonNull(previousDue, "previousDue"), intervalValue);
        };
    }

    /** The day the work order is created: lead-time days before the due date. */
    public static LocalDate workOrderDate(LocalDate due, int leadTimeDays) {
        return due.minusDays(leadTimeDays);
    }

    /** Whether the work order should exist by {@code today}. */
    public static boolean workOrderDue(LocalDate due, int leadTimeDays, LocalDate today) {
        return !today.isBefore(workOrderDate(due, leadTimeDays));
    }

    /** Overdue: the due date plus the grace period has passed (the caller knows the work is not done). */
    public static boolean overdue(LocalDate due, int gracePeriodDays, LocalDate today) {
        return today.isAfter(due.plusDays(gracePeriodDays));
    }
}
