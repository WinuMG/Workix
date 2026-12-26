package com.workix.maintenance.internal.domain;

import com.workix.equipment.MeterPoint;
import com.workix.equipment.MeterTrack;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** The expected due date of schedules by operating hours, worked out by hand (US-08.3). Now is 31 October 2026. */
class OperatingHoursTest {

    static final Instant NOW = Instant.parse("2026-10-31T08:00:00Z");
    static final BigDecimal CALENDAR = new BigDecimal("20");

    /** Each reading as {@code "2026-10-01T08:00:00Z 1000.0"}. */
    static MeterTrack track(String... readings) {
        return new MeterTrack(Arrays.stream(readings).map(reading -> {
            String[] parts = reading.split(" ");
            return new MeterPoint(Instant.parse(parts[0]), new BigDecimal(parts[1]), new BigDecimal(parts[1]));
        }).toList());
    }

    static LocalDate due(String hours, MeterTrack track) {
        return OperatingHours.expectedDueDate(track, new BigDecimal(hours), NOW, ZoneOffset.UTC, CALENDAR);
    }

    @Test
    void projectsFromTheAverageDailyUsageOfTheLast30Days() {
        // 300 hours in 30 days: 10 a day. 100 hours are left.
        assertThat(due("1400", track("2026-10-01T08:00:00Z 1000.0", "2026-10-31T08:00:00Z 1300.0")))
                .isEqualTo(LocalDate.of(2026, 11, 10));
    }

    @Test
    void whatRanBeforeTheLast30DaysDoesNotCount() {
        // Around the clock until 1 October, 10 hours a day since.
        assertThat(due("1400", track("2026-09-01T08:00:00Z 280.0", "2026-10-01T08:00:00Z 1000.0",
                "2026-10-31T08:00:00Z 1300.0"))).isEqualTo(LocalDate.of(2026, 11, 10));
        // One long stretch across the edge of the 30 days counts for the part inside it.
        assertThat(due("1400", track("2026-09-01T08:00:00Z 700.0", "2026-10-31T08:00:00Z 1300.0")))
                .isEqualTo(LocalDate.of(2026, 11, 10));
    }

    @Test
    void countsOnFromTheNewestReadingNotFromToday() {
        // Read ten days ago: 200 hours in the 20 days before it, so 100 hours are over today.
        assertThat(due("1300", track("2026-10-01T08:00:00Z 1000.0", "2026-10-21T08:00:00Z 1200.0")))
                .isEqualTo(LocalDate.of(2026, 10, 31));
    }

    @Test
    void usesTheWorkingCalendarUntilTheReadingsSayMore() {
        assertThat(due("1100", track("2026-10-31T08:00:00Z 1000.0"))).isEqualTo(LocalDate.of(2026, 11, 5));
        // Two readings on one day, and readings that are all older than 30 days, say nothing about this month.
        assertThat(due("1104", track("2026-10-31T04:00:00Z 1000.0", "2026-10-31T08:00:00Z 1004.0")))
                .isEqualTo(LocalDate.of(2026, 11, 5));
        assertThat(due("1300", track("2026-08-01T08:00:00Z 1000.0", "2026-09-20T08:00:00Z 1200.0")))
                .isEqualTo(LocalDate.of(2026, 9, 25));
    }

    @Test
    void onceTheHoursAreOverItIsDueOnTheDayTheyWere() {
        MeterTrack track = track("2026-10-01T08:00:00Z 1000.0", "2026-10-11T08:00:00Z 1100.0",
                "2026-10-31T08:00:00Z 1300.0");

        assertThat(due("1050", track)).isEqualTo(LocalDate.of(2026, 10, 6));
        assertThat(due("1300", track)).isEqualTo(LocalDate.of(2026, 10, 31));
        // Later readings do not move that day.
        assertThat(due("1050", track("2026-10-01T08:00:00Z 1000.0", "2026-10-11T08:00:00Z 1100.0")))
                .isEqualTo(LocalDate.of(2026, 10, 6));
    }

    @Test
    void equipmentThatStandsStillIsNotDueSoon() {
        assertThat(due("1400", track("2026-10-01T08:00:00Z 1000.0", "2026-10-31T08:00:00Z 1000.0")))
                .isEqualTo(LocalDate.of(2026, 10, 31).plusDays(OperatingHours.FURTHEST_DAYS));
        assertThat(due("99999", track("2026-10-01T08:00:00Z 1000.0", "2026-10-31T08:00:00Z 1000.1")))
                .isEqualTo(LocalDate.of(2026, 10, 31).plusDays(OperatingHours.FURTHEST_DAYS));
    }

    @Test
    void aDayHas24HoursWhateverTheMeterSays() {
        // Mistyped by a digit: 3000 hours in 30 days.
        assertThat(due("4240", track("2026-10-01T08:00:00Z 1000.0", "2026-10-31T08:00:00Z 4000.0")))
                .isEqualTo(LocalDate.of(2026, 11, 10));
    }

    @Test
    void theDayIsTheFactorysDay() {
        // 20:00 UTC on 9 November is already the 10th in Colombo.
        assertThat(OperatingHours.expectedDueDate(track("2026-10-01T20:00:00Z 1000.0", "2026-10-30T20:00:00Z 1290.0"),
                new BigDecimal("1390"), NOW, ZoneId.of("Asia/Colombo"), CALENDAR))
                .isEqualTo(LocalDate.of(2026, 11, 10));
    }
}
