package com.workix.analytics.internal.domain;

import com.workix.equipment.MeterPoint;
import com.workix.equipment.MeterTrack;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.workix.analytics.internal.domain.ReliabilityCalculatorTest.ALWAYS;
import static com.workix.analytics.internal.domain.ReliabilityCalculatorTest.breakdown;
import static com.workix.analytics.internal.domain.ReliabilityCalculatorTest.failure;
import static com.workix.analytics.internal.domain.ReliabilityCalculatorTest.press;
import static com.workix.analytics.internal.domain.ReliabilityCalculatorTest.week;
import static org.assertj.core.api.Assertions.assertThat;

/** Operating time from the hour meter (US-12.5) in the week from Monday 2 to Sunday 8 November 2026 in UTC. */
class MeteredTimeTest {

    static final TimeSpan WEEK = new TimeSpan(Instant.parse("2026-11-02T00:00:00Z"),
            Instant.parse("2026-11-09T00:00:00Z"));

    static MeterTrack track(String... readings) {
        return new MeterTrack(Arrays.stream(readings).map(reading -> {
            String[] parts = reading.split(" ");
            return new MeterPoint(Instant.parse(parts[0]), new BigDecimal(parts[1]), new BigDecimal(parts[1]));
        }).toList());
    }

    static Optional<Duration> metered(String... readings) {
        return MeteredTime.in(WEEK, track(readings), ZoneOffset.UTC);
    }

    @Test
    void readingsOnBothSidesOfThePeriodCoverIt() {
        // 10 hours a day, read at noon the day before and the day after.
        assertThat(metered("2026-11-01T12:00:00Z 100.0", "2026-11-09T12:00:00Z 180.0")).contains(Duration.ofHours(70));
    }

    @Test
    void aReadingOnTheFirstOrLastDayIsEnough() {
        assertThat(metered("2026-11-02T06:00:00Z 100.0", "2026-11-05T06:00:00Z 140.0", "2026-11-08T18:00:00Z 190.5"))
                .contains(Duration.ofMinutes(90 * 60 + 30));
    }

    @Test
    void readingsThatStartLaterOrStopEarlierDoNotCoverIt() {
        assertThat(metered("2026-11-03T00:00:00Z 100.0", "2026-11-09T12:00:00Z 180.0")).isEmpty();
        assertThat(metered("2026-11-01T12:00:00Z 100.0", "2026-11-07T23:59:59Z 180.0")).isEmpty();
        assertThat(MeteredTime.in(WEEK, null, ZoneOffset.UTC)).isEmpty();
        assertThat(MeteredTime.in(new TimeSpan(WEEK.start(), WEEK.start()), track("2026-11-02T00:00:00Z 1.0"),
                ZoneOffset.UTC)).isEmpty();
    }

    @Test
    void oneReadingOnASingleDayHasNothingToCompareWith() {
        TimeSpan monday = new TimeSpan(WEEK.start(), Instant.parse("2026-11-03T00:00:00Z"));

        assertThat(MeteredTime.in(monday, track("2026-11-02T08:00:00Z 100.0"), ZoneOffset.UTC)).isEmpty();
    }

    @Test
    void mtbfAndAvailabilityUseTheMeterInsteadOfTheScheduledTime() {
        Reliability figures = week(ReliabilityCalculatorTest.LATER).of(ALWAYS,
                List.of(breakdown("2026-11-04T10:00:00Z", "2026-11-04T20:00:00Z")),
                List.of(failure("2026-11-04T10:00:00Z")),
                track("2026-11-01T12:00:00Z 100.0", "2026-11-09T12:00:00Z 180.0"));

        // The scheduled time would say 168 - 10 = 158.
        assertThat(figures.operating()).isEqualTo(Duration.ofHours(70));
        assertThat(figures.metered()).isOne();
        assertThat(figures.scheduled()).isEqualTo(Duration.ofHours(168));
        assertThat(figures.mtbf()).contains(Duration.ofHours(70));
        // 70 / (70 + 10)
        assertThat(figures.availability()).contains(new BigDecimal("87.5"));
    }

    @Test
    void equipmentInstalledInThePeriodNeedsReadingsFromItsFirstDay() {
        // In service from Thursday: a reading that morning covers it.
        Reliability figures = week(ReliabilityCalculatorTest.LATER).of(press(LocalDate.of(2026, 11, 5), null),
                List.of(), List.of(), track("2026-11-05T00:00:00Z 0.0", "2026-11-09T00:00:00Z 48.0"));

        assertThat(figures.operating()).isEqualTo(Duration.ofHours(48));
        assertThat(figures.scheduled()).isEqualTo(Duration.ofHours(96));
    }

    @Test
    void withoutCoveringReadingsTheScheduledTimeStays() {
        Reliability figures = week(ReliabilityCalculatorTest.LATER).of(ALWAYS, List.of(), List.of(),
                track("2026-11-04T12:00:00Z 100.0"));

        assertThat(figures.operating()).isEqualTo(Duration.ofHours(168));
        assertThat(figures.metered()).isZero();
        assertThat(figures.plus(week(ReliabilityCalculatorTest.LATER).of(ALWAYS, List.of(), List.of(),
                track("2026-11-02T00:00:00Z 0.0", "2026-11-09T00:00:00Z 32.0"))).operating())
                .isEqualTo(Duration.ofHours(200));
    }
}
