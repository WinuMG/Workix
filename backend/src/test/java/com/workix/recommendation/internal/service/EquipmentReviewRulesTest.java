package com.workix.recommendation.internal.service;

import com.workix.analytics.ReliabilityFigures;
import com.workix.analytics.ReliabilityFigures.EquipmentFigures;
import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.DowntimeHistory;
import com.workix.failureanalysis.DowntimeHistory.DowntimePeriod;
import com.workix.failureanalysis.EquipmentFailures;
import com.workix.failureanalysis.EquipmentFailures.FailureSummary;
import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.failureanalysis.FailureCategory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.RecommendationThresholds;
import com.workix.recommendation.ReviewOutcome;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import com.workix.recommendation.internal.domain.ReviewPeriods;
import com.workix.recommendation.internal.service.RuleCheck.Acceptance;
import com.workix.workorder.CorrectiveOrders;
import com.workix.workorder.CorrectiveOrders.CorrectiveOrder;
import com.workix.workorder.WorkOrderPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** The four rules of US-13.3 (sub-task 13.3.3), with the other modules as mocks of their public interfaces. */
class EquipmentReviewRulesTest {

    /** 20:00 UTC is already 3 November in Colombo. */
    static final Instant NOW = Instant.parse("2026-11-02T20:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final LocalDate TODAY = LocalDate.of(2026, 11, 3);
    static final ReviewPeriods PERIODS =
            ReviewPeriods.of(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 6, 1), 90);

    final UUID press = UUID.randomUUID();
    final EquipmentCatalog equipment = mock(EquipmentCatalog.class);
    final EquipmentInvestigations investigations = mock(EquipmentInvestigations.class);
    final ReliabilityFigures reliability = mock(ReliabilityFigures.class);
    final EquipmentFailures failures = mock(EquipmentFailures.class);
    final DowntimeHistory history = mock(DowntimeHistory.class);
    final OrganizationSettingsLookup settings = mock(OrganizationSettingsLookup.class);
    final DowntimeEvidence downtime = new DowntimeEvidence(history, failures, settings, CLOCK);

    @BeforeEach
    void aCriticalPress() {
        machine(EquipmentStatus.RUNNING);
        given(settings.timeZone()).willReturn(ZoneId.of("Asia/Colombo"));
        thresholds(new RecommendationThresholds(3, 90, 20, 20, 3, 3, 60, new BigDecimal("1000.00")));
    }

    void machine(EquipmentStatus status) {
        given(equipment.find(press)).willReturn(Optional.of(
                new EquipmentSummary(press, "PRS-01", "Press", status, Criticality.CRITICAL)));
    }

    void thresholds(RecommendationThresholds thresholds) {
        given(settings.recommendationThresholds()).willReturn(thresholds);
    }

    void figures(LocalDate from, LocalDate to, EquipmentFigures figures) {
        given(reliability.between(from, to, press)).willReturn(Optional.ofNullable(figures));
        given(reliability.between(from, to)).willReturn(figures == null ? List.of() : List.of(figures));
    }

    void figures(ReviewPeriods.Days days, EquipmentFigures figures) {
        figures(days.from(), days.to(), figures);
    }

    EquipmentFigures failing(int times, long mtbfHours) {
        return new EquipmentFigures(press, times, Duration.ofHours(1000), times == 0 ? null
                : Duration.ofHours(mtbfHours), 0, null, Duration.ZERO, BigDecimal.ZERO, "USD");
    }

    EquipmentFigures repaired(int times, long mttrMinutes) {
        return new EquipmentFigures(press, times, Duration.ofHours(1000), null, times,
                times == 0 ? null : Duration.ofMinutes(mttrMinutes), Duration.ZERO, BigDecimal.ZERO, "USD");
    }

    EquipmentFigures costing(String amount) {
        return new EquipmentFigures(press, 1, Duration.ofHours(1000), null, 1, null, Duration.ofHours(12),
                new BigDecimal(amount), "USD");
    }

    /** Accepting any of them opens an investigation of the machine, linked to the recommendation (13.3.4). */
    void opensAnInvestigation(RuleCheck rule, String about) {
        UUID recommendation = UUID.randomUUID();
        UUID manager = UUID.randomUUID();
        UUID investigation = UUID.randomUUID();
        given(investigations.open(press, about, recommendation, manager)).willReturn(investigation);
        assertThat(rule.startWork(press, new Acceptance(recommendation, manager)))
                .containsExactly(new Work(ActionType.INVESTIGATION, investigation));
        assertThat(rule.acknowledgedOnly()).isFalse();
    }

    @Nested
    class DecliningMtbf {

        final DecliningMtbfRule rule =
                new DecliningMtbfRule(equipment, investigations, reliability, failures, settings, CLOCK);

        /** The 90 days up to yesterday, and the 90 before them. */
        void windows(EquipmentFigures earlier, EquipmentFigures latest) {
            figures(TODAY.minusDays(180), TODAY.minusDays(91), earlier);
            figures(TODAY.minusDays(90), TODAY.minusDays(1), latest);
        }

        @ParameterizedTest
        @CsvSource({"3, 100, 3, 80, true", "3, 100, 3, 81, false", "3, 100, 5, 40, true",
                "2, 100, 3, 40, false", "3, 100, 2, 40, false", "3, 100, 3, 120, false", "3, 0, 3, 0, false"})
        void needsTwentyPercentLessAndThreeFailuresInBothPeriods(int failuresBefore, long before, int failuresNow,
                long now, boolean found) {
            windows(failing(failuresBefore, before), failing(failuresNow, now));
            assertThat(rule.check(press).isPresent()).isEqualTo(found);
            assertThat(rule.candidates().contains(press)).isEqualTo(found);
        }

        @Test
        void usesTheOrganizationsThresholds() {
            thresholds(new RecommendationThresholds(3, 30, 50, 20, 1, 3, 60, null));
            figures(TODAY.minusDays(60), TODAY.minusDays(31), failing(1, 100));
            figures(TODAY.minusDays(30), TODAY.minusDays(1), failing(1, 51));
            assertThat(rule.check(press)).isEmpty();
            figures(TODAY.minusDays(30), TODAY.minusDays(1), failing(1, 50));
            assertThat(rule.check(press)).isPresent();
        }

        @Test
        void equipmentThatIsNewOrRetiredIsLeftAlone() {
            windows(null, failing(5, 10));
            assertThat(rule.check(press)).isEmpty();
            assertThat(rule.candidates()).isEmpty();

            windows(failing(3, 100), failing(5, 10));
            machine(EquipmentStatus.RETIRED);
            assertThat(rule.check(press)).isEmpty();
        }

        @Test
        void showsBothValuesAndTheFailuresThatStoppedIt() {
            windows(failing(3, 100), failing(4, 60));
            given(failures.between(eq(press), any(), any())).willReturn(List.of(
                    new FailureSummary(UUID.randomUUID(), "FR-000009", FailureCategory.ELECTRICAL, NOW, true),
                    new FailureSummary(UUID.randomUUID(), "FR-000008", FailureCategory.UNKNOWN, NOW, false)));

            Finding finding = rule.check(press).orElseThrow();

            assertThat(finding.priority()).isEqualTo(WorkOrderPriority.HIGH);
            assertThat(finding.summary())
                    .isEqualTo("It ran 60 hours between failures in the last 90 days, "
                            + "40% less than the 100 hours before.");
            assertThat(finding.evidence().metrics()).contains(Metric.of("MTBF, last 90 days", 60, "hours"),
                    Metric.of("Failures, 90 days before", 3, null));
            assertThat(finding.evidence().thresholds()).containsExactly(Metric.of("Lower by at least", 20, "%"),
                    Metric.of("Failures in each period, at least", 3, null));
            assertThat(finding.evidence().records()).extracting(LinkedRecord::label).containsExactly("FR-000009");
        }

        @Test
        void staysQuietWhileThePeriodStillContainsTheTimeBeforeTheWork() {
            assertThat(rule.quietUntil(TODAY)).isEqualTo(TODAY.plusDays(91));
        }

        /** No failure at all is the best result, although there is no mean time then. */
        @Test
        void theReviewCountsAllOperatingTimeWhenItDidNotFail() {
            figures(PERIODS.before(), failing(4, 250));
            figures(PERIODS.after(), failing(0, 0));

            Comparison comparison = rule.compare(press, PERIODS);

            assertThat(comparison.after()).isEqualByComparingTo("1000");
            assertThat(comparison.note()).contains("did not fail");
            assertThat(comparison.suggestion(10)).contains(ReviewOutcome.IMPROVED);
        }

        @Test
        void theReviewNeedsBothPeriods() {
            figures(PERIODS.before(), failing(4, 250));
            assertThat(rule.compare(press, PERIODS).suggestion(10)).isEmpty();
        }

        @Test
        void acceptingOpensAnInvestigation() {
            opensAnInvestigation(rule, "It fails more often than before");
        }
    }

    @Nested
    class IncreasingMttr {

        final IncreasingMttrRule rule =
                new IncreasingMttrRule(equipment, investigations, reliability, downtime, settings, CLOCK);

        void windows(EquipmentFigures earlier, EquipmentFigures latest) {
            figures(TODAY.minusDays(180), TODAY.minusDays(91), earlier);
            figures(TODAY.minusDays(90), TODAY.minusDays(1), latest);
        }

        @ParameterizedTest
        @CsvSource({"3, 100, 3, 120, true", "3, 100, 3, 119, false", "2, 100, 3, 300, false",
                "3, 100, 2, 300, false", "3, 100, 3, 50, false"})
        void needsTwentyPercentMoreAndThreeRepairsInBothPeriods(int repairsBefore, long before, int repairsNow,
                long now, boolean found) {
            windows(repaired(repairsBefore, before), repaired(repairsNow, now));
            assertThat(rule.check(press).isPresent()).isEqualTo(found);
            assertThat(rule.candidates().contains(press)).isEqualTo(found);
        }

        @Test
        void showsTheLongestRepairsFirst() {
            windows(repaired(3, 60), repaired(3, 90));
            UUID quick = UUID.randomUUID();
            UUID slow = UUID.randomUUID();
            given(history.overlapping(any(), any(), eq(press))).willReturn(List.of(
                    new DowntimePeriod(press, NOW.minus(Duration.ofHours(50)), NOW.minus(Duration.ofHours(49)), false,
                            quick),
                    new DowntimePeriod(press, NOW.minus(Duration.ofHours(40)), NOW.minus(Duration.ofHours(37)), false,
                            slow),
                    new DowntimePeriod(press, NOW.minus(Duration.ofHours(30)), NOW.minus(Duration.ofHours(20)), true,
                            null),
                    new DowntimePeriod(press, NOW.minus(Duration.ofHours(5)), null, false, UUID.randomUUID())));
            given(failures.findAll(any())).willReturn(Map.of(
                    quick, new FailureSummary(quick, "FR-000001", FailureCategory.HYDRAULIC, NOW, true),
                    slow, new FailureSummary(slow, "FR-000002", FailureCategory.HYDRAULIC, NOW, true)));

            Finding finding = rule.check(press).orElseThrow();

            assertThat(finding.summary())
                    .isEqualTo("A repair took 1.5 hours on average in the last 90 days, "
                            + "50% longer than the 1 hour before.");
            assertThat(finding.evidence().records()).extracting(LinkedRecord::label, LinkedRecord::note)
                    .containsExactly(tuple("FR-000002", "Repaired in 3 hours"),
                            tuple("FR-000001", "Repaired in 1 hour"));
        }

        @Test
        void theReviewComparesTheRepairTimes() {
            figures(PERIODS.before(), repaired(3, 60));
            figures(PERIODS.after(), repaired(1, 120));
            assertThat(rule.compare(press, PERIODS).suggestion(10)).contains(ReviewOutcome.WORSE);
            figures(PERIODS.after(), repaired(0, 0));
            assertThat(rule.compare(press, PERIODS).suggestion(10)).isEmpty();
        }

        @Test
        void acceptingOpensAnInvestigation() {
            opensAnInvestigation(rule, "Repairs take longer than before");
        }
    }

    @Nested
    class RepeatedCorrective {

        final CorrectiveOrders orders = mock(CorrectiveOrders.class);
        final RepeatedCorrectiveRule rule =
                new RepeatedCorrectiveRule(equipment, investigations, orders, settings, CLOCK);

        List<CorrectiveOrder> created(int times) {
            return IntStream.range(0, times).mapToObj(i -> new CorrectiveOrder(UUID.randomUUID(), "WO-00000" + i,
                    "Repair " + i, NOW.minusSeconds(i))).toList();
        }

        @Test
        void needsThreeOrdersWithinSixtyDays() {
            Instant since = NOW.minus(Duration.ofDays(60));
            given(orders.between(eq(press), eq(since), any())).willReturn(created(2));
            assertThat(rule.check(press)).isEmpty();

            given(orders.between(eq(press), eq(since), any())).willReturn(created(3));
            Finding finding = rule.check(press).orElseThrow();
            assertThat(finding.summary()).isEqualTo("3 corrective work orders within 60 days.");
            assertThat(finding.evidence().thresholds()).containsExactly(Metric.of("At least", 3, "orders"),
                    Metric.of("Within", 60, "days"));
            assertThat(finding.evidence().records()).extracting(LinkedRecord::label)
                    .containsExactly("WO-000000", "WO-000001", "WO-000002");
        }

        @Test
        void usesTheOrganizationsThresholds() {
            thresholds(new RecommendationThresholds(3, 90, 20, 20, 3, 5, 10, null));
            given(orders.equipmentWithAtLeast(5, NOW.minus(Duration.ofDays(10)))).willReturn(Set.of(press));
            assertThat(rule.candidates()).containsExactly(press);
            given(orders.between(eq(press), eq(NOW.minus(Duration.ofDays(10))), any())).willReturn(created(4));
            assertThat(rule.check(press)).isEmpty();
            assertThat(rule.quietUntil(TODAY)).isEqualTo(TODAY.plusDays(11));
        }

        @Test
        void theReviewComparesTheNumberOfOrders() {
            ZoneId zone = ZoneId.of("Asia/Colombo");
            given(orders.between(press, PERIODS.before().from().atStartOfDay(zone).toInstant(),
                    PERIODS.before().to().plusDays(1).atStartOfDay(zone).toInstant())).willReturn(created(4));
            given(orders.between(press, PERIODS.after().from().atStartOfDay(zone).toInstant(),
                    PERIODS.after().to().plusDays(1).atStartOfDay(zone).toInstant())).willReturn(created(4));
            assertThat(rule.compare(press, PERIODS).suggestion(10)).contains(ReviewOutcome.NO_CHANGE);
        }

        @Test
        void acceptingOpensAnInvestigation() {
            opensAnInvestigation(rule, "It needs corrective work again and again");
        }
    }

    @Nested
    class HighDowntimeCost {

        final HighDowntimeCostRule rule =
                new HighDowntimeCostRule(equipment, investigations, reliability, downtime, settings, CLOCK);

        void months(String october, String november) {
            figures(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), costing(october));
            figures(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), costing(november));
        }

        @Test
        void needsMoreThanTheLimitInOneMonth() {
            months("1000.00", "1000.00");
            assertThat(rule.check(press)).isEmpty();
            assertThat(rule.candidates()).isEmpty();

            months("0", "1000.01");
            Finding finding = rule.check(press).orElseThrow();
            assertThat(finding.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
            assertThat(finding.summary())
                    .isEqualTo("Its unplanned downtime in November 2026 cost 1,000.01 USD, the limit is 1,000.00 USD.");
            assertThat(finding.evidence().thresholds())
                    .containsExactly(new Metric("Cost in a month, more than", new BigDecimal("1000"), "USD"));
            assertThat(rule.candidates()).containsExactly(press);
        }

        /** What happened on the last day of a month is only known in the next one. */
        @Test
        void theMonthBeforeStillCounts() {
            months("2500", "10");
            assertThat(rule.check(press).orElseThrow().summary()).contains("October 2026 cost 2,500.00 USD");
            assertThat(rule.candidates()).containsExactly(press);
        }

        @Test
        void withoutALimitTheRuleIsOff() {
            months("9999999", "9999999");
            thresholds(new RecommendationThresholds(3, 90, 20, 20, 3, 3, 60, null));
            assertThat(rule.check(press)).isEmpty();
            assertThat(rule.candidates()).isEmpty();
        }

        @Test
        void staysQuietUntilAMonthThatBeganAfterTheWork() {
            assertThat(rule.quietUntil(LocalDate.of(2026, 11, 20))).isEqualTo(LocalDate.of(2027, 1, 1));
        }

        @Test
        void theReviewComparesTheCost() {
            figures(PERIODS.before(), costing("5000"));
            figures(PERIODS.after(), costing("1000"));
            Comparison comparison = rule.compare(press, PERIODS);
            assertThat(comparison.unit()).isEqualTo("USD");
            assertThat(comparison.suggestion(10)).contains(ReviewOutcome.IMPROVED);
        }

        @Test
        void acceptingOpensAnInvestigation() {
            opensAnInvestigation(rule, "Its downtime costs too much");
        }
    }
}
