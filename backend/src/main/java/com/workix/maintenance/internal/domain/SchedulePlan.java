package com.workix.maintenance.internal.domain;

import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * What a preventive schedule plans (FR-03): the work, how often, from what the next due date is counted, the
 * checklist, and when the work order is created and counts as overdue.
 *
 * @param nextDueDate       the due date of the coming cycle
 * @param leadTimeDays      days before the due date the work order is created, 0 to 365
 * @param gracePeriodDays   days after the due date before the work counts as overdue, 0 to 365
 * @param needsLineShutdown the production line must stop for the work (higher priority impact)
 * @param tasks             the checklist template, in order
 */
public record SchedulePlan(String title, String maintenanceInstructions, int intervalValue, IntervalUnit intervalUnit,
        DueBasis dueBasis, LocalDate nextDueDate, int leadTimeDays, int gracePeriodDays, boolean needsLineShutdown,
        List<String> tasks) {

    public SchedulePlan {
        title = requireText(title, "title");
        maintenanceInstructions = Text.blankToNull(maintenanceInstructions);
        Objects.requireNonNull(intervalUnit, "intervalUnit");
        dueBasis = dueBasis == null ? DueBasis.FLOATING : dueBasis;
        Objects.requireNonNull(nextDueDate, "nextDueDate");
        if (intervalValue < 1 || intervalValue > 999) {
            throw new IllegalArgumentException("intervalValue must be from 1 to 999");
        }
        if (leadTimeDays < 0 || leadTimeDays > 365 || gracePeriodDays < 0 || gracePeriodDays > 365) {
            throw new IllegalArgumentException("lead time and grace period must be from 0 to 365 days");
        }
        tasks = tasks == null ? List.of()
                : tasks.stream().map(Text::blankToNull).filter(Objects::nonNull).toList();
    }

    private static String requireText(String value, String name) {
        String clean = Text.blankToNull(value);
        if (clean == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        return clean;
    }
}
