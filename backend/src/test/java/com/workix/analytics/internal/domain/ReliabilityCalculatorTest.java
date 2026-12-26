package com.workix.analytics.internal.domain;

import com.workix.analytics.internal.domain.ReliabilityCalculator.Downtime;
import com.workix.equipment.EquipmentFleet.FleetEquipment;
import com.workix.failureanalysis.DowntimeHistory.DowntimePeriod;
import com.workix.failureanalysis.DowntimeHistory.Failure;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.workix.analytics.internal.domain.WorkingCalendarTest.hours;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The definitions of FR-09 against numbers worked out by hand (US-12.1, 12.1.2). Unless a test says otherwise, the
 * period is the week from Monday 2 to Sunday 8 November 2026 in UTC, around the clock: 7 x 24 = 168 scheduled hours.
 */
class ReliabilityCalculatorTest {

    static final Instant LATER = Instant.parse("2026-12-01T00:00:00Z");
    static final UUID PRESS = UUID.randomUUID();
    static final UUID REPORT = UUID.randomUUID();

    static ReliabilityCalculator week(Instant now) {
        return calculator(ZoneOffset.UTC, now, "24.00", "24.00");
    }

    static ReliabilityCalculator calculator(ZoneId zone, Instant now, String weekday, String weekend) {
        return new ReliabilityCalculator(
                ReportingPeriod.of(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 8), zone, now),
                new WorkingCalendar(zone, hours(weekday, weekend)));
    }

    static FleetEquipment press(LocalDate installed, String retiredAt) {
        return new FleetEquipment(PRESS, "PRS-01", "Main press", installed,
                retiredAt == null ? null : Instant.parse(retiredAt), new BigDecimal("150.00"));
    }

    static final FleetEquipment ALWAYS = press(null, null);

    static DowntimePeriod breakdown(String start, String end) {
        return period(start, end, false, REPORT);
    }

    static DowntimePeriod period(String start, String end, boolean planned, UUID report) {
        return new DowntimePeriod(PRESS, Instant.parse(start), end == null ? null : Instant.parse(end), planned,
                report);
    }

    static Failure failure(String at) {
        return new Failure(PRESS, Instant.parse(at));
    }

    static Duration hoursOf(double hours) {
        return Duration.ofMinutes(Math.round(hours * 60));
    }

    @Test
    void aWeekWithEventsCrossingBothEdges() {
        Reliability week = week(LATER).of(ALWAYS, List.of(
                // 20:00 on Sunday until 04:00 on Monday: only the 4 hours of Monday belong to this week.
                breakdown("2026-11-01T20:00:00Z", "2026-11-02T04:00:00Z"),
                breakdown("2026-11-04T10:00:00Z", "2026-11-04T16:00:00Z"),
                period("2026-11-05T06:00:00Z", "2026-11-05T14:00:00Z", true, null),
                // A power cut: unplanned, but nobody repaired the press.
                period("2026-11-06T08:00:00Z", "2026-11-06T10:00:00Z", false, null),
                // 22:00 on Sunday until 03:00 on Monday: 2 hours belong to this week.
                breakdown("2026-11-08T22:00:00Z", "2026-11-09T03:00:00Z")),
                List.of(failure("2026-11-01T20:00:00Z"), failure("2026-11-04T10:00:00Z"),
                        failure("2026-11-08T22:00:00Z")));

        assertThat(week.scheduled()).isEqualTo(hoursOf(168));
        assertThat(week.planned()).isEqualTo(hoursOf(8));
        // 4 + 6 + 2 + 2
        assertThat(week.unplanned()).isEqualTo(hoursOf(14));
        // 168 - 8 - 14
        assertThat(week.operating()).isEqualTo(hoursOf(146));
        // The first failure happened the week before. 146 / 2
        assertThat(week.failures()).isEqualTo(2);
        assertThat(week.mtbf()).contains(hoursOf(73));
        // (4 + 6 + 2) / 3
        assertThat(week.repairs()).isEqualTo(3);
        assertThat(week.mttr()).contains(hoursOf(4));
        // 146 / (146 + 14) = 91.25 %
        assertThat(week.availability()).contains(new BigDecimal("91.3"));
        // 14 x 150
        assertThat(week.downtimeCost()).isEqualByComparingTo("2100.00");
    }

    @Test
    void anEventLongerThanThePeriodFillsIt() {
        Reliability week = week(LATER).of(ALWAYS,
                List.of(breakdown("2026-10-20T00:00:00Z", "2026-11-20T00:00:00Z")), List.of());

        assertThat(week.unplanned()).isEqualTo(hoursOf(168));
        assertThat(week.operating()).isZero();
        assertThat(week.availability()).contains(new BigDecimal("0.0"));
    }

    @Test
    void anOpenEventCountsUpToNowAndIsNoRepairYet() {
        // Wednesday noon: 60 hours of the week have passed.
        Reliability week = week(Instant.parse("2026-11-04T12:00:00Z")).of(ALWAYS,
                List.of(breakdown("2026-11-04T09:00:00Z", null)), List.of(failure("2026-11-04T09:00:00Z")));

        assertThat(week.scheduled()).isEqualTo(hoursOf(60));
        assertThat(week.unplanned()).isEqualTo(hoursOf(3));
        assertThat(week.mtbf()).contains(hoursOf(57));
        assertThat(week.repairs()).isZero();
        assertThat(week.mttr()).isEmpty();
        // 57 / 60
        assertThat(week.availability()).contains(new BigDecimal("95.0"));
    }

    @Test
    void withoutFailuresThereIsNoMtbf() {
        Reliability week = week(LATER).of(ALWAYS, List.of(), List.of());

        assertThat(week.mtbf()).isEmpty();
        assertThat(week.mttr()).isEmpty();
        assertThat(week.availability()).contains(new BigDecimal("100.0"));
        assertThat(week.downtimeCost()).isEqualByComparingTo("0");
    }

    @Test
    void theEdgesOfThePeriodAreMidnightAtTheFactory() {
        // In Colombo (+5:30) the week starts on Sunday 18:30 UTC, so 5.5 of these 6 hours belong to it.
        Reliability week = calculator(ZoneId.of("Asia/Colombo"), LATER, "24.00", "24.00").of(ALWAYS,
                List.of(breakdown("2026-11-01T18:00:00Z", "2026-11-02T00:00:00Z")),
                List.of(failure("2026-11-01T18:45:00Z")));

        assertThat(week.unplanned()).isEqualTo(hoursOf(5.5));
        assertThat(week.failures()).isEqualTo(1);
        assertThat(week.downtimeCost()).isEqualByComparingTo("825.00");
    }

    @Test
    void scheduledTimeFollowsTheWorkingHours() {
        // Two shifts on weekdays: 5 x 16 = 80. Down 10 hours: 70 operating.
        Reliability week = calculator(ZoneOffset.UTC, LATER, "16.00", "0.00").of(ALWAYS,
                List.of(breakdown("2026-11-03T06:00:00Z", "2026-11-03T16:00:00Z")),
                List.of(failure("2026-11-03T06:00:00Z")));

        assertThat(week.scheduled()).isEqualTo(hoursOf(80));
        assertThat(week.mtbf()).contains(hoursOf(70));
        assertThat(week.availability()).contains(new BigDecimal("87.5"));
    }

    @Test
    void operatingTimeIsNeverNegative() {
        // Down from Monday to Saturday midnight, 120 hours, while only 80 were scheduled.
        Reliability week = calculator(ZoneOffset.UTC, LATER, "16.00", "0.00").of(ALWAYS,
                List.of(breakdown("2026-11-02T00:00:00Z", "2026-11-07T00:00:00Z")), List.of());

        assertThat(week.operating()).isZero();
        assertThat(week.unplanned()).isEqualTo(hoursOf(120));
    }

    @Test
    void equipmentCountsFromItsInstallationUntilItsRetirement() {
        // Installed on Wednesday, retired on Saturday noon: 3.5 days.
        FleetEquipment press = press(LocalDate.of(2026, 11, 4), "2026-11-07T12:00:00Z");

        Reliability week = week(LATER).of(press, List.of(breakdown("2026-11-07T10:00:00Z", null)),
                List.of(failure("2026-11-07T10:00:00Z")));

        assertThat(week.scheduled()).isEqualTo(hoursOf(84));
        assertThat(week.unplanned()).as("downtime ends with the equipment").isEqualTo(hoursOf(2));
        assertThat(week.mtbf()).contains(hoursOf(82));
        assertThat(week(LATER).of(press(LocalDate.of(2026, 11, 20), null), List.of(), List.of()))
                .as("not installed yet").isEqualTo(Reliability.NONE);
    }

    @Test
    void severalMachinesWeighByTheirHoursAndEvents() {
        Reliability one = week(LATER).of(ALWAYS,
                List.of(breakdown("2026-11-03T00:00:00Z", "2026-11-03T08:00:00Z")),
                List.of(failure("2026-11-03T00:00:00Z")));
        Reliability other = week(LATER).of(ALWAYS,
                List.of(breakdown("2026-11-03T00:00:00Z", "2026-11-03T02:00:00Z"),
                        breakdown("2026-11-04T00:00:00Z", "2026-11-04T02:00:00Z")),
                List.of(failure("2026-11-03T00:00:00Z"), failure("2026-11-04T00:00:00Z")));

        Reliability both = one.plus(other);

        // Operating (160 + 164) / 3 failures; repairs (8 + 2 + 2) / 3; 324 / 336.
        assertThat(both.mtbf()).contains(hoursOf(108));
        assertThat(both.mttr()).contains(hoursOf(4));
        assertThat(both.availability()).contains(new BigDecimal("96.4"));
        assertThat(both.downtimeCost()).isEqualByComparingTo("1800.00");
    }

    @Test
    void theTrendSplitsAnEventBetweenItsDays() {
        ReliabilityCalculator week = week(LATER);
        List<DowntimePeriod> downtime = List.of(
                breakdown("2026-11-03T22:00:00Z", "2026-11-04T03:00:00Z"),
                period("2026-11-04T10:00:00Z", "2026-11-04T11:30:00Z", true, null));
        List<ReportingPeriod.Part> days =
                ReportingPeriod.of(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 8), ZoneOffset.UTC, LATER).parts();

        assertThat(days).hasSize(7);
        assertThat(days.stream().map(day -> week.downtimeIn(day, ALWAYS, downtime)).toList()).startsWith(
                Downtime.NONE,
                new Downtime(Duration.ZERO, hoursOf(2)),
                new Downtime(hoursOf(1.5), hoursOf(3)),
                Downtime.NONE);
    }
}
