package com.workix.analytics.internal.domain;

import com.workix.analytics.AnalyticsErrorCode;
import com.workix.shared.error.BusinessRuleException;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * The calendar days a report is about, both inclusive, in the factory's time zone (FR-09). What has not happened yet
 * does not count: {@code span} ends now at the latest.
 *
 * @param today the current day in the factory's time zone
 * @param span  the same period as moments
 */
public record ReportingPeriod(LocalDate from, LocalDate to, ZoneId zone, LocalDate today, TimeSpan span) {

    static final int MAX_YEARS = 5;

    /** Without dates a report is about the last 30 days, today included. */
    static final int DEFAULT_DAYS = 30;

    private static final int LONGEST_BY_DAY = 31;
    private static final int LONGEST_BY_WEEK = 183;

    /**
     * @param from {@code null} for {@value #DEFAULT_DAYS} days up to {@code to}
     * @param to   {@code null} for today; a day still to come is allowed, for example the end of this month
     * @throws BusinessRuleException {@code INVALID_PERIOD}
     */
    public static ReportingPeriod of(LocalDate from, LocalDate to, ZoneId zone, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, zone);
        LocalDate last = to != null ? to : today;
        LocalDate first = from != null ? from : last.minusDays(DEFAULT_DAYS - 1L);
        if (last.isBefore(first)) {
            throw invalid("The period ends before it starts.");
        }
        if (first.isAfter(today)) {
            throw invalid("The period has not begun yet.");
        }
        if (last.isAfter(first.plusYears(MAX_YEARS))) {
            throw invalid("The period can be at most " + MAX_YEARS + " years.");
        }
        Instant start = first.atStartOfDay(zone).toInstant();
        Instant end = last.plusDays(1).atStartOfDay(zone).toInstant();
        return new ReportingPeriod(first, last, zone, today, new TimeSpan(start, end.isBefore(now) ? end : now));
    }

    private static BusinessRuleException invalid(String message) {
        return new BusinessRuleException(AnalyticsErrorCode.INVALID_PERIOD, message);
    }

    /** The last day of the period that has begun. */
    public LocalDate lastDaySoFar() {
        return to.isBefore(today) ? to : today;
    }

    /** Days for up to a month, weeks for up to half a year, calendar months for longer periods. */
    public Step step() {
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        if (days <= LONGEST_BY_DAY) {
            return Step.DAY;
        }
        return days <= LONGEST_BY_WEEK ? Step.WEEK : Step.MONTH;
    }

    /**
     * The period cut into {@link #step() steps}, up to today. Weeks start on Monday and months on the 1st, so the
     * first and the last part can be shorter.
     */
    public List<Part> parts() {
        Step step = step();
        List<Part> parts = new ArrayList<>();
        LocalDate day = from;
        while (!day.isAfter(lastDaySoFar())) {
            LocalDate next = step.next(day);
            LocalDate last = next.minusDays(1).isAfter(to) ? to : next.minusDays(1);
            TimeSpan whole = new TimeSpan(day.atStartOfDay(zone).toInstant(),
                    last.plusDays(1).atStartOfDay(zone).toInstant());
            parts.add(new Part(day, last, whole.clipTo(span)));
            day = next;
        }
        return parts;
    }

    /** How a trend cuts up its period. */
    public enum Step {
        DAY,
        WEEK,
        MONTH;

        LocalDate next(LocalDate day) {
            return switch (this) {
                case DAY -> day.plusDays(1);
                case WEEK -> day.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
                case MONTH -> day.with(TemporalAdjusters.firstDayOfNextMonth());
            };
        }
    }

    /** One step of the trend: {@code from} to {@code to}, both inclusive. */
    public record Part(LocalDate from, LocalDate to, TimeSpan span) {
    }
}
