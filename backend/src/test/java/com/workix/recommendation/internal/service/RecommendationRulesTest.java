package com.workix.recommendation.internal.service;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.RepeatFailures;
import com.workix.failureanalysis.RepeatFailures.Failure;
import com.workix.failureanalysis.RepeatFailures.RepeatFailure;
import com.workix.inventory.CriticalSpares;
import com.workix.inventory.CriticalSpares.SpareStock;
import com.workix.maintenance.OverdueSchedules;
import com.workix.maintenance.OverdueSchedules.OverdueSchedule;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.RecommendationThresholds;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import com.workix.workorder.WorkOrderPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** Each rule on its own (US-13.1, sub-task 13.1.4): when it fires, its priority and evidence, and what accepting does. */
class RecommendationRulesTest {

    static final Instant NOW = Instant.parse("2026-11-02T20:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final UUID MANAGER = UUID.randomUUID();

    final UUID press = UUID.randomUUID();
    final EquipmentCatalog equipment = mock(EquipmentCatalog.class);

    @BeforeEach
    void aCriticalPress() {
        machine(EquipmentStatus.RUNNING, Criticality.CRITICAL);
    }

    void machine(EquipmentStatus status, Criticality criticality) {
        given(equipment.find(press)).willReturn(Optional.of(
                new EquipmentSummary(press, "PRS-01", "Press", status, criticality)));
    }

    @Nested
    class RepeatedFailures {

        final RepeatFailures failures = mock(RepeatFailures.class);
        final RepeatFailureRule rule = new RepeatFailureRule(failures, equipment);

        RepeatFailure repeated(FailureCategory category, int times) {
            List<Failure> found = new ArrayList<>();
            for (int i = 0; i < times; i++) {
                found.add(new Failure(UUID.randomUUID(), "FR-00000" + i, NOW.minusSeconds(3600L * (times - i))));
            }
            return new RepeatFailure(press, category, found, 3, 30, null);
        }

        @Test
        void nothingRepeatedIsNoFinding() {
            given(failures.of(press)).willReturn(List.of());
            assertThat(rule.check(press)).isEmpty();
        }

        @Test
        void aRepeatFailureNamesTheFailuresNewestFirst() {
            given(failures.of(press)).willReturn(List.of(repeated(FailureCategory.HYDRAULIC, 4)));

            Finding finding = rule.check(press).orElseThrow();

            assertThat(finding.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
            assertThat(finding.summary()).isEqualTo("4 hydraulic failures within 30 days.");
            assertThat(finding.evidence().metrics()).containsExactly(Metric.of("Hydraulic failures", 4, null));
            assertThat(finding.evidence().thresholds()).containsExactly(
                    Metric.of("Failures of the same kind", 3, null), Metric.of("Within", 30, "days"));
            assertThat(finding.evidence().records()).extracting(LinkedRecord::label)
                    .containsExactly("FR-000003", "FR-000002", "FR-000001", "FR-000000");
        }

        @Test
        void severalKindsAreOneRecommendationWithAnInvestigationEach() {
            UUID hydraulic = UUID.randomUUID();
            UUID electrical = UUID.randomUUID();
            given(failures.of(press)).willReturn(List.of(repeated(FailureCategory.ELECTRICAL, 3),
                    repeated(FailureCategory.HYDRAULIC, 3)));
            given(failures.ensureInvestigation(press, FailureCategory.ELECTRICAL, MANAGER))
                    .willReturn(Optional.of(electrical));
            given(failures.ensureInvestigation(press, FailureCategory.HYDRAULIC, MANAGER))
                    .willReturn(Optional.of(hydraulic));

            assertThat(rule.check(press).orElseThrow().summary())
                    .isEqualTo("3 electrical failures and 3 hydraulic failures within 30 days.");
            assertThat(rule.startWork(press, MANAGER)).containsExactly(
                    new Work(ActionType.INVESTIGATION, electrical), new Work(ActionType.INVESTIGATION, hydraulic));
        }

        @Test
        void retiredEquipmentIsLeftAlone() {
            machine(EquipmentStatus.RETIRED, Criticality.CRITICAL);
            given(failures.of(press)).willReturn(List.of(repeated(FailureCategory.HYDRAULIC, 3)));
            assertThat(rule.check(press)).isEmpty();
        }
    }

    @Nested
    class OverdueMaintenance {

        /** 20:00 UTC is already the next day in Colombo. */
        static final LocalDate TODAY = LocalDate.of(2026, 11, 3);

        final OverdueSchedules schedules = mock(OverdueSchedules.class);
        final OrganizationSettingsLookup settings = mock(OrganizationSettingsLookup.class);
        final OverdueMaintenanceRule rule = new OverdueMaintenanceRule(schedules, equipment, settings, CLOCK);

        @BeforeEach
        void settings() {
            given(settings.timeZone()).willReturn(ZoneId.of("Asia/Colombo"));
            given(settings.recommendationThresholds()).willReturn(
                    new RecommendationThresholds(5, 90, 20, 20, 3, 3, 60, null));
        }

        OverdueSchedule schedule(String title, long daysOverdue, UUID workOrder) {
            return new OverdueSchedule(UUID.randomUUID(), press, title, TODAY.minusDays(daysOverdue), daysOverdue,
                    workOrder);
        }

        @Test
        void usesTheOrganizationsThresholdAndDay() {
            given(schedules.overdueBy(TODAY, 5)).willReturn(List.of(schedule("Grease", 9, null),
                    schedule("Filter", 6, null)));
            assertThat(rule.candidates()).containsExactly(press);

            given(schedules.overdueBy(TODAY, 5, press)).willReturn(List.of());
            assertThat(rule.check(press)).isEmpty();
        }

        @Test
        void tellsWhatIsOverdueAndForHowLong() {
            given(schedules.overdueBy(TODAY, 5, press)).willReturn(List.of(schedule("Grease bearings", 9, null)));

            Finding finding = rule.check(press).orElseThrow();

            assertThat(finding.priority()).isEqualTo(WorkOrderPriority.HIGH);
            assertThat(finding.summary()).isEqualTo("Grease bearings is 9 days overdue.");
            assertThat(finding.evidence().metrics()).contains(Metric.of("Longest overdue", 9, "days"));
            assertThat(finding.evidence().thresholds()).containsExactly(Metric.of("Overdue by more than", 5, "days"));
            assertThat(finding.evidence().records()).singleElement().satisfies(record -> {
                assertThat(record.label()).isEqualTo("Grease bearings");
                assertThat(record.note()).isEqualTo("Due on 25 Oct 2026, no work order yet");
            });
        }

        @Test
        void acceptingLeadsToTheWorkOrderOfEverySchedule() {
            OverdueSchedule grease = schedule("Grease", 9, null);
            OverdueSchedule filter = schedule("Filter", 6, UUID.randomUUID());
            UUID created = UUID.randomUUID();
            given(schedules.overdueBy(TODAY, 5, press)).willReturn(List.of(grease, filter));
            given(schedules.ensureWorkOrder(grease.scheduleId(), TODAY)).willReturn(Optional.of(created));
            given(schedules.ensureWorkOrder(filter.scheduleId(), TODAY))
                    .willReturn(Optional.of(filter.workOrderId()));

            assertThat(rule.check(press).orElseThrow().summary())
                    .isEqualTo("2 preventive maintenance jobs are overdue, Grease by 9 days.");
            assertThat(rule.startWork(press, MANAGER)).containsExactly(new Work(ActionType.WORK_ORDER, created),
                    new Work(ActionType.WORK_ORDER, filter.workOrderId()));
        }
    }

    @Nested
    class CriticalStock {

        final UUID part = UUID.randomUUID();
        final CriticalSpares spares = mock(CriticalSpares.class);
        final CriticalStockRule rule = new CriticalStockRule(spares);

        void stock(String onHand, String reserved, String minimum, boolean belowMinimum) {
            BigDecimal available = new BigDecimal(onHand).subtract(new BigDecimal(reserved));
            given(spares.find(part)).willReturn(Optional.of(new SpareStock(part, "SEAL-63", "Seal kit", "SET",
                    new BigDecimal(onHand), new BigDecimal(reserved), available, new BigDecimal(minimum),
                    belowMinimum)));
        }

        @Test
        void enoughStockAndUnknownPartsAreNoFinding() {
            stock("2.000", "0", "2.000", false);
            assertThat(rule.check(part)).isEmpty();
            assertThat(rule.check(UUID.randomUUID())).isEmpty();
        }

        @Test
        void lessThanTheMinimumIsHigh() {
            stock("3.000", "1.500", "2.000", true);

            Finding finding = rule.check(part).orElseThrow();

            assertThat(finding.priority()).isEqualTo(WorkOrderPriority.HIGH);
            assertThat(finding.summary()).isEqualTo("Only 1.5 SET available, the minimum is 2 SET.");
            assertThat(finding.evidence().metrics()).containsExactly(
                    new Metric("Available", new BigDecimal("1.5"), "SET"),
                    new Metric("On hand", new BigDecimal("3"), "SET"),
                    new Metric("Reserved", new BigDecimal("1.5"), "SET"));
            assertThat(finding.evidence().thresholds())
                    .containsExactly(new Metric("Minimum stock", new BigDecimal("2"), "SET"));
        }

        @Test
        void nothingLeftIsCritical() {
            stock("1", "1", "2", true);
            assertThat(rule.check(part).orElseThrow().priority()).isEqualTo(WorkOrderPriority.CRITICAL);
            assertThat(rule.check(part).orElseThrow().summary()).startsWith("None available");
        }

        @Test
        void acceptingIsOnlyAnAcknowledgement() {
            assertThat(rule.acknowledgedOnly()).isTrue();
            assertThat(rule.startWork(part, MANAGER)).isEmpty();
            given(spares.belowMinimum()).willReturn(List.of());
            assertThat(Set.copyOf(rule.candidates())).isEmpty();
        }
    }
}
