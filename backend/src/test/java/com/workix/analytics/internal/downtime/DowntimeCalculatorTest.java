package com.workix.analytics.internal.downtime;

import com.workix.analytics.internal.downtime.DowntimeReport.CategoryDowntime;
import com.workix.analytics.internal.downtime.DowntimeReport.Figures;
import com.workix.analytics.internal.downtime.DowntimeReport.Period;
import com.workix.equipment.EquipmentDowntimeCost.DowntimeCost;
import com.workix.equipment.EquipmentDowntimeCost.Source;
import com.workix.equipment.EquipmentPlacements.EquipmentPlacement;
import com.workix.failureanalysis.DowntimeReason;
import com.workix.failureanalysis.DowntimeRecords.DowntimeRecord;
import com.workix.failureanalysis.FailureCategory;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Downtime figures against numbers worked out by hand (US-12.6, sub-task 12.6.3; FR-09). The factory is in Colombo
 * (UTC+5:30), so its October starts at 2026-09-30 18:30 UTC and its November at 2026-10-31 18:30 UTC.
 * <pre>
 * Period 1 October to 30 November, now 2026-11-10 08:00 UTC.
 *                                          October            November           cost
 * Press  100/h  hydraulic breakdown        2 h unplanned (+ 2 h before the period)  200
 * Press         planned maintenance        3 h planned                           0
 * Mixer   60/h  electrical breakdown       1 h unplanned      3 h unplanned    240
 * Boiler  10/h  material shortage, open                       1.5 h unplanned   15
 * </pre>
 */
class DowntimeCalculatorTest {

    static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");
    static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");
    static final Period OCTOBER_AND_NOVEMBER =
            new Period(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 30), COLOMBO);

    static final UUID PRODUCTION = UUID.randomUUID();
    static final UUID PRESS = UUID.randomUUID();
    static final UUID MIXER = UUID.randomUUID();
    static final UUID BOILER = UUID.randomUUID();
    static final Map<UUID, EquipmentPlacement> PLACEMENTS = Map.of(
            PRESS, new EquipmentPlacement(PRESS, "PRS-01", "Press", PRODUCTION, "Production",
                    new DowntimeCost(new BigDecimal("100"), Source.EQUIPMENT)),
            MIXER, new EquipmentPlacement(MIXER, "MIX-01", "Mixer", PRODUCTION, "Production",
                    new DowntimeCost(new BigDecimal("60"), Source.DEPARTMENT)),
            BOILER, new EquipmentPlacement(BOILER, "BLR-01", "Boiler", null, null,
                    new DowntimeCost(new BigDecimal("10"), Source.ORGANIZATION)));

    static final List<DowntimeRecord> RECORDS = List.of(
            down(PRESS, "2026-09-30T16:30:00Z", "2026-09-30T20:30:00Z", DowntimeReason.BREAKDOWN,
                    FailureCategory.HYDRAULIC),
            down(PRESS, "2026-10-05T04:00:00Z", "2026-10-05T07:00:00Z", DowntimeReason.PLANNED_MAINTENANCE, null),
            down(MIXER, "2026-10-31T17:30:00Z", "2026-10-31T21:30:00Z", DowntimeReason.BREAKDOWN,
                    FailureCategory.ELECTRICAL),
            down(BOILER, "2026-11-10T06:30:00Z", null, DowntimeReason.MATERIAL_SHORTAGE, null));

    static DowntimeRecord down(UUID equipment, String from, String to, DowntimeReason reason,
            FailureCategory category) {
        return new DowntimeRecord(UUID.randomUUID(), equipment, Instant.parse(from),
                to == null ? null : Instant.parse(to), reason, category);
    }

    static Figures figures(String planned, String unplanned, int events, String cost) {
        return new Figures(Duration.parse(planned), Duration.parse(unplanned), events, new BigDecimal(cost));
    }

    static DowntimeReport calculate(List<DowntimeRecord> records) {
        return DowntimeCalculator.calculate(OCTOBER_AND_NOVEMBER, NOW, records, PLACEMENTS);
    }

    @Test
    void total() {
        DowntimeReport report = calculate(RECORDS);

        assertThat(report.total()).isEqualTo(figures("PT3H", "PT7H30M", 4, "455.00"));
        assertThat(report.total().total()).isEqualTo(Duration.parse("PT10H30M"));
    }

    @Test
    void byEquipment() {
        assertThat(calculate(RECORDS).byEquipment())
                .extracting(row -> row.assetCode() + " " + row.costPerHour().source(), row -> row.figures())
                .containsExactly(
                        tuple("PRS-01 EQUIPMENT", figures("PT3H", "PT2H", 2, "200.00")),
                        tuple("MIX-01 DEPARTMENT", figures("PT0S", "PT4H", 1, "240.00")),
                        tuple("BLR-01 ORGANIZATION",
                                figures("PT0S", "PT1H30M", 1, "15.00")));
    }

    @Test
    void byDepartment() {
        assertThat(calculate(RECORDS).byDepartment()).containsExactly(
                new DowntimeReport.DepartmentDowntime(PRODUCTION, "Production", figures("PT3H", "PT6H", 3, "440.00")),
                new DowntimeReport.DepartmentDowntime(null, null, figures("PT0S", "PT1H30M", 1, "15.00")));
    }

    @Test
    void byFailureCategory() {
        assertThat(calculate(RECORDS).byFailureCategory()).containsExactly(
                new CategoryDowntime(null, figures("PT3H", "PT1H30M", 2, "15.00")),
                new CategoryDowntime(FailureCategory.ELECTRICAL, figures("PT0S", "PT4H", 1, "240.00")),
                new CategoryDowntime(FailureCategory.HYDRAULIC, figures("PT0S", "PT2H", 1, "200.00")));
    }

    @Test
    void byMonthSplitsAnEventAtMidnightInTheFactory() {
        assertThat(calculate(RECORDS).byMonth()).containsExactly(
                new DowntimeReport.MonthDowntime(YearMonth.of(2026, 10), figures("PT3H", "PT3H", 3, "260.00")),
                new DowntimeReport.MonthDowntime(YearMonth.of(2026, 11), figures("PT0S", "PT4H30M", 2, "195.00")));
    }

    @Test
    void downtimeOutsideThePeriodDoesNotCount() {
        DowntimeReport report = calculate(List.of(
                down(PRESS, "2026-09-30T10:00:00Z", "2026-09-30T18:30:00Z", DowntimeReason.BREAKDOWN, null),
                down(PRESS, "2026-11-30T18:30:00Z", "2026-11-30T20:00:00Z", DowntimeReason.BREAKDOWN, null)));

        assertThat(report.total()).isEqualTo(figures("PT0S", "PT0S", 0, "0.00"));
        assertThat(report.byEquipment()).isEmpty();
        assertThat(report.byMonth()).extracting(row -> row.figures().events()).containsExactly(0, 0);
    }

    @Test
    void openDowntimeStopsAtTheEndOfAPastPeriod() {
        Period october = new Period(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), COLOMBO);

        DowntimeReport report = DowntimeCalculator.calculate(october, NOW,
                List.of(down(BOILER, "2026-10-31T16:30:00Z", null, DowntimeReason.UTILITY_FAILURE, null)), PLACEMENTS);

        assertThat(report.total()).isEqualTo(figures("PT0S", "PT2H", 1, "20.00"));
    }

    @Test
    void aDayWithAClockChangeHasItsRealLength() {
        // Berlin leaves summer time on 2026-10-25: that day has 25 hours.
        Period day = new Period(LocalDate.of(2026, 10, 25), LocalDate.of(2026, 10, 25), ZoneId.of("Europe/Berlin"));

        DowntimeReport report = DowntimeCalculator.calculate(day, NOW,
                List.of(down(PRESS, "2026-10-20T00:00:00Z", "2026-10-30T00:00:00Z", DowntimeReason.BREAKDOWN, null)),
                PLACEMENTS);

        assertThat(report.total()).isEqualTo(figures("PT0S", "PT25H", 1, "2500.00"));
    }

    @Test
    void costIsRoundedOnceAtTheEnd() {
        // Three times 20 minutes at 10 an hour: 3.333... each, 10.00 together (not 3 x 3.33 = 9.99).
        DowntimeReport report = calculate(List.of(
                down(BOILER, "2026-10-05T04:00:00Z", "2026-10-05T04:20:00Z", DowntimeReason.OTHER, null),
                down(BOILER, "2026-10-06T04:00:00Z", "2026-10-06T04:20:00Z", DowntimeReason.OTHER, null),
                down(BOILER, "2026-10-07T04:00:00Z", "2026-10-07T04:20:00Z", DowntimeReason.OTHER, null)));

        assertThat(report.total().cost()).isEqualByComparingTo("10.00");
        assertThat(Figures.hours(Duration.ofMinutes(20))).isEqualByComparingTo("0.33");
    }

    @Test
    void everyMonthOfThePeriodIsListed() {
        Period period = new Period(LocalDate.of(2025, 12, 31), LocalDate.of(2026, 3, 1), COLOMBO);

        assertThat(DowntimeCalculator.calculate(period, NOW, List.of(), PLACEMENTS).byMonth())
                .extracting(row -> row.month().toString())
                .containsExactly("2025-12", "2026-01", "2026-02", "2026-03");
    }
}
