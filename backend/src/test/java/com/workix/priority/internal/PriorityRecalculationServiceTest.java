package com.workix.priority.internal;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentStatus;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityFactors;
import com.workix.workorder.UnfinishedWorkOrders;
import com.workix.workorder.UnfinishedWorkOrders.UnfinishedWorkOrder;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

/**
 * Recalculation of unfinished work orders when an input changes by itself (US-07.1, sub-task 07.1.4): only the
 * changed rating is worked out again, unchanged ratings store nothing, and orders never calculated are left alone.
 */
class PriorityRecalculationServiceTest {

    /** 2026-11-20 08:00 in Colombo, where the organization is. */
    static final Instant NOW = Instant.parse("2026-11-20T02:30:00Z");
    static final LocalDate TODAY = LocalDate.of(2026, 11, 20);
    static final PriorityWeights WEIGHTS = new PriorityWeights(new BigDecimal("0.20"), new BigDecimal("0.25"),
            new BigDecimal("0.20"), new BigDecimal("0.25"), new BigDecimal("0.10"));

    final UUID equipment = UUID.randomUUID();
    PriorityAssessmentRepository assessments;
    PriorityEngine engine;
    UnfinishedWorkOrders workOrders;
    PriorityRecalculationService recalculation;

    @BeforeEach
    void setUp() {
        assessments = mock(PriorityAssessmentRepository.class);
        engine = mock(PriorityEngine.class);
        workOrders = mock(UnfinishedWorkOrders.class);
        OrganizationSettingsLookup settings = mock(OrganizationSettingsLookup.class);
        given(settings.timeZone()).willReturn(ZoneId.of("Asia/Colombo"));
        given(assessments.findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(any())).willReturn(Optional.empty());
        recalculation = new PriorityRecalculationService(assessments, engine, workOrders, settings,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    UnfinishedWorkOrder order(WorkOrderType type, LocalDate dueDate, PriorityFactors latest) {
        UUID id = UUID.randomUUID();
        if (latest != null) {
            PriorityAssessment assessment = new PriorityAssessment(id, new PriorityWeightSet("PRI-1.0", WEIGHTS),
                    AssessmentCause.WORK_ORDER_CREATED, PriorityCalculator.calculate(latest, WEIGHTS, "PRI-1.0"));
            given(assessments.findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(id))
                    .willReturn(Optional.of(assessment));
        }
        return new UnfinishedWorkOrder(id, equipment, type, dueDate);
    }

    @Nested
    class EquipmentStatus_ {

        @Test
        void stoppingRaisesTheUrgencyToFiveAndKeepsTheOtherRatings() {
            UnfinishedWorkOrder repair = order(WorkOrderType.CORRECTIVE, null, new PriorityFactors(4, 4, 4, 3, 3));
            given(workOrders.forEquipment(equipment)).willReturn(List.of(repair));

            int recalculated = recalculation.equipmentStatusChanged(equipment, EquipmentStatus.STOPPED);

            assertThat(recalculated).isOne();
            then(engine).should().assessWorkOrder(repair.id(), new PriorityFactors(4, 4, 4, 3, 5),
                    AssessmentCause.EQUIPMENT_STATUS_CHANGED);
        }

        @Test
        void restartingLowersTheUrgencyToWhatTheDueDateGives() {
            UnfinishedWorkOrder repair = order(WorkOrderType.CORRECTIVE, null, new PriorityFactors(4, 4, 4, 3, 5));
            UnfinishedWorkOrder service = order(WorkOrderType.PREVENTIVE, TODAY.plusDays(5),
                    new PriorityFactors(4, 1, 2, 1, 5));
            given(workOrders.forEquipment(equipment)).willReturn(List.of(repair, service));

            recalculation.equipmentStatusChanged(equipment, EquipmentStatus.RUNNING);

            then(engine).should().assessWorkOrder(repair.id(), new PriorityFactors(4, 4, 4, 3, 3),
                    AssessmentCause.EQUIPMENT_STATUS_CHANGED);
            then(engine).should().assessWorkOrder(service.id(), new PriorityFactors(4, 1, 2, 1, 2),
                    AssessmentCause.EQUIPMENT_STATUS_CHANGED);
        }

        @Test
        void maintenanceCountsAsStopped() {
            UnfinishedWorkOrder repair = order(WorkOrderType.CORRECTIVE, null, new PriorityFactors(4, 4, 4, 3, 5));
            given(workOrders.forEquipment(equipment)).willReturn(List.of(repair));

            int recalculated = recalculation.equipmentStatusChanged(equipment, EquipmentStatus.UNDER_MAINTENANCE);

            assertThat(recalculated).isZero();
            then(engine).should(never()).assessWorkOrder(any(), any(), any());
        }

        @Test
        void ordersNeverCalculatedKeepTheirPriority() {
            UnfinishedWorkOrder manual = order(WorkOrderType.PREVENTIVE, TODAY, null);
            given(workOrders.forEquipment(equipment)).willReturn(List.of(manual));

            assertThat(recalculation.equipmentStatusChanged(equipment, EquipmentStatus.STOPPED)).isZero();
            then(engine).should(never()).assessWorkOrder(any(), any(), any());
        }
    }

    @Nested
    class Criticality_ {

        @Test
        void aNewCriticalityReplacesTheCriticalityRating() {
            UnfinishedWorkOrder repair = order(WorkOrderType.CORRECTIVE, null, new PriorityFactors(3, 2, 2, 2, 3));
            given(workOrders.forEquipment(equipment)).willReturn(List.of(repair));

            recalculation.criticalityChanged(equipment, Criticality.CRITICAL);

            then(engine).should().assessWorkOrder(repair.id(), new PriorityFactors(5, 2, 2, 2, 3),
                    AssessmentCause.CRITICALITY_CHANGED);
        }

        @Test
        void keepsTheStoppedUrgencyOfTheBreakdownReport() {
            UnfinishedWorkOrder repair = order(WorkOrderType.CORRECTIVE, null, new PriorityFactors(3, 4, 4, 3, 5));
            given(workOrders.forEquipment(equipment)).willReturn(List.of(repair));

            recalculation.criticalityChanged(equipment, Criticality.LOW);

            then(engine).should().assessWorkOrder(repair.id(), new PriorityFactors(1, 4, 4, 3, 5),
                    AssessmentCause.CRITICALITY_CHANGED);
        }

        @Test
        void aRepeatedEventStoresNothing() {
            UnfinishedWorkOrder repair = order(WorkOrderType.CORRECTIVE, null, new PriorityFactors(5, 2, 2, 2, 3));
            given(workOrders.forEquipment(equipment)).willReturn(List.of(repair));

            assertThat(recalculation.criticalityChanged(equipment, Criticality.CRITICAL)).isZero();
            then(engine).should(never()).assessWorkOrder(any(), any(), any());
        }
    }

    @Nested
    class DueDates {

        @Test
        void looksSevenDaysAheadInTheOrganizationsTimeZone() {
            given(workOrders.dueOnOrBefore(any())).willReturn(List.of());

            recalculation.dueDatesApproached();

            then(workOrders).should().dueOnOrBefore(TODAY.plusDays(7));
        }

        @Test
        void urgencyRisesAsTheDueDateComesCloserAndPasses() {
            UnfinishedWorkOrder inAWeek = order(WorkOrderType.PREVENTIVE, TODAY.plusDays(7),
                    new PriorityFactors(3, 1, 2, 1, 1));
            UnfinishedWorkOrder inTwoDays = order(WorkOrderType.PREVENTIVE, TODAY.plusDays(2),
                    new PriorityFactors(3, 1, 2, 1, 2));
            UnfinishedWorkOrder overdue = order(WorkOrderType.PREVENTIVE, TODAY.minusDays(1),
                    new PriorityFactors(3, 1, 2, 1, 3));
            UnfinishedWorkOrder unchanged = order(WorkOrderType.PREVENTIVE, TODAY.plusDays(6),
                    new PriorityFactors(3, 1, 2, 1, 2));
            given(workOrders.dueOnOrBefore(any())).willReturn(List.of(inAWeek, inTwoDays, overdue, unchanged));

            int recalculated = recalculation.dueDatesApproached();

            assertThat(recalculated).isEqualTo(3);
            then(engine).should().assessWorkOrder(inAWeek.id(), new PriorityFactors(3, 1, 2, 1, 2),
                    AssessmentCause.DUE_DATE_APPROACHED);
            then(engine).should().assessWorkOrder(inTwoDays.id(), new PriorityFactors(3, 1, 2, 1, 3),
                    AssessmentCause.DUE_DATE_APPROACHED);
            then(engine).should().assessWorkOrder(overdue.id(), new PriorityFactors(3, 1, 2, 1, 4),
                    AssessmentCause.DUE_DATE_APPROACHED);
            then(engine).should(never()).assessWorkOrder(unchanged.id(), new PriorityFactors(3, 1, 2, 1, 2),
                    AssessmentCause.DUE_DATE_APPROACHED);
        }

        @Test
        void stoppedEquipmentKeepsTheHighestUrgency() {
            UnfinishedWorkOrder overdue = order(WorkOrderType.CORRECTIVE, TODAY.minusDays(3),
                    new PriorityFactors(4, 4, 4, 3, 5));
            given(workOrders.dueOnOrBefore(any())).willReturn(List.of(overdue));

            assertThat(recalculation.dueDatesApproached()).isZero();
        }
    }
}
