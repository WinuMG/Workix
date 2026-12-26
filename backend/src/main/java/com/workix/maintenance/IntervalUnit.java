package com.workix.maintenance;

import java.time.LocalDate;

/** The unit of a preventive schedule's interval (FR-03): every n days, weeks or months, or every n operating hours. */
public enum IntervalUnit {

    DAYS,
    WEEKS,
    /** Calendar months: from the 31st, a shorter month ends on its last day. */
    MONTHS,
    /** Operating hours on the equipment's meter (US-08.3). When they are over depends on how much it runs. */
    HOURS;

    public static final int MAX_CALENDAR_INTERVAL = 999;
    public static final int MAX_HOURS_INTERVAL = 99_999;

    /** The longest interval in this unit. */
    public int maxInterval() {
        return this == HOURS ? MAX_HOURS_INTERVAL : MAX_CALENDAR_INTERVAL;
    }

    /** {@code date} plus {@code count} of this unit; not for {@link #HOURS}, which are not on a calendar. */
    public LocalDate add(LocalDate date, int count) {
        return switch (this) {
            case DAYS -> date.plusDays(count);
            case WEEKS -> date.plusWeeks(count);
            case MONTHS -> date.plusMonths(count);
            case HOURS -> throw new IllegalStateException("Operating hours cannot be added to a date");
        };
    }
}
