package com.workix.maintenance;

import java.time.LocalDate;

/** The unit of a preventive schedule's interval (FR-03): every n days, weeks or months. */
public enum IntervalUnit {

    DAYS,
    WEEKS,
    /** Calendar months: from the 31st, a shorter month ends on its last day. */
    MONTHS;

    /** {@code date} plus {@code count} of this unit. */
    public LocalDate add(LocalDate date, int count) {
        return switch (this) {
            case DAYS -> date.plusDays(count);
            case WEEKS -> date.plusWeeks(count);
            case MONTHS -> date.plusMonths(count);
        };
    }
}
