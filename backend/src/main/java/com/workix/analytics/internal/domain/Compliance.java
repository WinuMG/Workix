package com.workix.analytics.internal.domain;

import com.workix.workorder.WorkOrderFigures.DueOrder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Optional;

/**
 * Preventive maintenance compliance (FR-03): preventive orders completed by their due date ÷ preventive orders due in
 * the period × 100.
 *
 * @param due       orders that were due, cancelled ones left out
 * @param completedOnTime those completed on or before the due date, in the factory's time zone
 */
public record Compliance(int due, int completedOnTime) {

    /**
     * An order due today that is not done yet can still make it, so it does not count until tomorrow.
     *
     * @param orders the preventive orders due in the period, up to {@code today}
     */
    public static Compliance of(Collection<DueOrder> orders, LocalDate today, ZoneId zone) {
        int due = 0;
        int onTime = 0;
        for (DueOrder order : orders) {
            if (order.completedAt() == null) {
                due += order.dueDate().isBefore(today) ? 1 : 0;
                continue;
            }
            due++;
            onTime += LocalDate.ofInstant(order.completedAt(), zone).isAfter(order.dueDate()) ? 0 : 1;
        }
        return new Compliance(due, onTime);
    }

    /** Percent with one decimal; empty when nothing was due. */
    public Optional<BigDecimal> percent() {
        return due == 0 ? Optional.empty() : Optional.of(Amounts.percent(completedOnTime, due));
    }
}
