package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.analytics.internal.domain.TimeSpan;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Cuts a period into calendar months, so a report over years reads one month at a time. */
final class MonthlyParts {

    private MonthlyParts() {
    }

    /** The months of the period in order, the first and last cut off; together they are exactly the period. */
    static List<TimeSpan> of(ReportingPeriod period) {
        List<TimeSpan> parts = new ArrayList<>();
        Instant end = period.span().end();
        Instant start = period.span().start();
        LocalDate nextMonth = period.from().withDayOfMonth(1).plusMonths(1);
        while (start.isBefore(end)) {
            Instant next = nextMonth.atStartOfDay(period.zone()).toInstant();
            Instant stop = next.isBefore(end) ? next : end;
            parts.add(new TimeSpan(start, stop));
            start = stop;
            nextMonth = nextMonth.plusMonths(1);
        }
        return parts;
    }
}
