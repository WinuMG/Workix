package com.workix.analytics.internal.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WorkingCalendarTest {

    /** The same hours from Monday to Friday, and {@code weekend} hours on Saturday and Sunday. */
    static Map<DayOfWeek, BigDecimal> hours(String weekday, String weekend) {
        Map<DayOfWeek, BigDecimal> hours = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            hours.put(day, new BigDecimal(day.getValue() <= 5 ? weekday : weekend));
        }
        return hours;
    }

    static TimeSpan span(String start, String end) {
        return new TimeSpan(Instant.parse(start), Instant.parse(end));
    }

    @Test
    void aroundTheClockIsAllTheTime() {
        WorkingCalendar calendar = new WorkingCalendar(ZoneOffset.UTC, hours("24.00", "24.00"));

        assertThat(calendar.scheduled(span("2026-11-02T00:00:00Z", "2026-11-09T00:00:00Z")))
                .isEqualTo(Duration.ofHours(168));
    }

    @Test
    void aWeekOfTwoShiftsWithoutWeekends() {
        WorkingCalendar calendar = new WorkingCalendar(ZoneOffset.UTC, hours("16.00", "0.00"));

        // Monday 2 to Sunday 8 November: 5 x 16.
        assertThat(calendar.scheduled(span("2026-11-02T00:00:00Z", "2026-11-09T00:00:00Z")))
                .isEqualTo(Duration.ofHours(80));
    }

    @Test
    void partOfADayCountsForTheSamePartOfItsHours() {
        WorkingCalendar calendar = new WorkingCalendar(ZoneOffset.UTC, hours("8.00", "0.00"));

        // Monday from 12:00 (4 of 8 hours) and Tuesday until 06:00 (2 of 8).
        assertThat(calendar.scheduled(span("2026-11-02T12:00:00Z", "2026-11-03T06:00:00Z")))
                .isEqualTo(Duration.ofHours(6));
    }

    @Test
    void daylightSavingMakesADay23Or25HoursLong() {
        WorkingCalendar calendar = new WorkingCalendar(ZoneId.of("Europe/Berlin"), hours("24.00", "24.00"));

        // Clocks went forward on 29 March 2026 and back on 25 October 2026.
        assertThat(calendar.scheduled(span("2026-03-28T23:00:00Z", "2026-03-29T22:00:00Z")))
                .isEqualTo(Duration.ofHours(23));
        assertThat(calendar.scheduled(span("2026-10-24T22:00:00Z", "2026-10-25T23:00:00Z")))
                .isEqualTo(Duration.ofHours(25));
    }
}
