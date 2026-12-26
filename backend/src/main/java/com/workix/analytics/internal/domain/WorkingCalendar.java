package com.workix.analytics.internal.domain;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * Turns the organization's working hours into scheduled time (FR-09: "hours the equipment was meant to run"). The
 * calendar says how many hours a weekday has, not which ones, so a part of a day counts for the same part of its
 * hours: at noon, half of today's hours have been scheduled.
 */
public final class WorkingCalendar {

    private static final BigDecimal WHOLE_DAY = BigDecimal.valueOf(24);
    private static final BigDecimal MILLIS_PER_HOUR = BigDecimal.valueOf(Duration.ofHours(1).toMillis());

    private final ZoneId zone;
    private final Map<DayOfWeek, BigDecimal> hours;

    /** Most equipment is in service for the whole period, so the same span is asked for again and again. */
    private final Map<TimeSpan, Duration> known = new HashMap<>();

    public WorkingCalendar(ZoneId zone, Map<DayOfWeek, BigDecimal> hours) {
        this.zone = zone;
        this.hours = new EnumMap<>(hours);
    }

    /** How long equipment that is in service for all of {@code span} was meant to run in it. */
    public Duration scheduled(TimeSpan span) {
        return known.computeIfAbsent(span, this::calculate);
    }

    private Duration calculate(TimeSpan span) {
        long millis = 0;
        LocalDate day = LocalDate.ofInstant(span.start(), zone);
        Instant dayStart = day.atStartOfDay(zone).toInstant();
        while (dayStart.isBefore(span.end())) {
            LocalDate next = day.plusDays(1);
            Instant dayEnd = next.atStartOfDay(zone).toInstant();
            TimeSpan wholeDay = new TimeSpan(dayStart, dayEnd);
            long length = wholeDay.duration().toMillis();
            long inside = span.clipTo(wholeDay).duration().toMillis();
            millis += scheduledMillis(day.getDayOfWeek(), length) * inside / length;
            day = next;
            dayStart = dayEnd;
        }
        return Duration.ofMillis(millis);
    }

    /** Around the clock means the whole day, also when daylight saving makes it 23 or 25 hours long. */
    private long scheduledMillis(DayOfWeek day, long length) {
        BigDecimal scheduled = hours.getOrDefault(day, BigDecimal.ZERO);
        return scheduled.compareTo(WHOLE_DAY) >= 0
                ? length
                : Math.min(length, scheduled.multiply(MILLIS_PER_HOUR).longValue());
    }
}
