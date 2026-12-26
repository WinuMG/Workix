package com.workix.maintenance.internal.domain;

import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * What a preventive schedule plans (FR-03): the work, how often, from what the next due date is counted, the
 * checklist, and when the work order is created and counts as overdue.
 *
 * @param nextDueDate       the due date of the coming cycle; for operating hours the expected one
 * @param nextDueHours      the running hours at which the coming cycle is due; {@code null} for calendar schedules
 * @param leadTimeDays      days before the due date the work order is created, 0 to 365
 * @param gracePeriodDays   days after the due date before the work counts as overdue, 0 to 365
 * @param needsLineShutdown the production line must stop for the work (higher priority impact)
 * @param tasks             the checklist template, in order
 */
public record SchedulePlan(String title, String maintenanceInstructions, int intervalValue, IntervalUnit intervalUnit,
        DueBasis dueBasis, LocalDate nextDueDate, BigDecimal nextDueHours, int leadTimeDays, int gracePeriodDays, boolean needsLineShutdown,
        List<String> tasks) {

    public SchedulePlan {
        title = requireText(title, "title");
        maintenanceInstructions = Text.blankToNull(maintenanceInstructions);
        Objects.requireNonNull(intervalUnit, "intervalUnit");
        dueBasis = dueBasis == null ? DueBasis.FLOATING : dueBasis;
        Objects.requireNonNull(nextDueDate, "nextDueDate");
        if (intervalValue < 1 || intervalValue > intervalUnit.maxInterval()) {
            throw new IllegalArgumentException("intervalValue must be from 1 to " + intervalUnit.maxInterval());
        }
        if ((intervalUnit == IntervalUnit.HOURS) != (nextDueHours != null)) {
            throw new IllegalArgumentException("nextDueHours belongs to schedules by operating hours, and only there");
        }
        if (intervalUnit == IntervalUnit.HOURS && dueBasis == DueBasis.FIXED) {
            throw new IllegalArgumentException("operating hours are counted from the last completion");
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
