package com.workix.priority;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCriticalityChanged;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.organization.OrganizationDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.UnfinishedWorkOrders;
import com.workix.workorder.UnfinishedWorkOrders.UnfinishedWorkOrder;
import com.workix.workorder.WorkOrderPriorities;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

/**
 * Module test of the priority engine: it stores every calculation, sets the result on the work order through
 * {@link WorkOrderPriorities} and publishes {@link PriorityUpdated}; new weights get a new algorithm version. It
 * recalculates unfinished orders when their equipment stops, restarts or changes criticality (sub-task 07.1.4).
 */
@WorkixModuleTest
@RecordApplicationEvents
class PriorityModuleIT {

    @MockitoBean
    OrganizationSettingsLookup settings;

    /** The due-date job lists the organizations through it; this test does not run the job. */
    @MockitoBean
    OrganizationDirectory organizations;

    @MockitoBean
    WorkOrderPriorities workOrders;

    @MockitoBean
    UnfinishedWorkOrders unfinished;

    /** Overrides (US-07.2) name who made them; these tests make none. */
    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    UserDirectory users;

    @Autowired
    PriorityEngine engine;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID workOrder;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        workOrder = workOrderRow();
        given(settings.priorityWeights()).willReturn(weights("0.20", "0.25", "0.20", "0.25", "0.10"));
        given(workOrders.applyCalculated(any(), any(), any())).willReturn(true);
        given(settings.timeZone()).willReturn(ZoneOffset.UTC);
    }

    /** The order's equipment, as the order row refers to it. */
    UUID equipmentOf(UUID order) {
        return jdbc.queryForObject("select equipment_id from work_order where id = ?", UUID.class, order);
    }

    List<String> causes() {
        return jdbc.queryForList("""
                select cause || ' ' || rating_criticality || rating_severity || rating_impact || rating_safety
                       || rating_urgency
                from priority_assessment where organization_id = ? and work_order_id = ? order by created_at, id""",
                String.class, organization, workOrder);
    }

    static PriorityWeights weights(String c, String s, String i, String r, String u) {
        return new PriorityWeights(new BigDecimal(c), new BigDecimal(s), new BigDecimal(i), new BigDecimal(r),
                new BigDecimal(u));
    }

    /** Calculations refer to a work order and its equipment, so the rows must exist (the modules are mocked). */
    UUID workOrderRow() {
        UUID equipment = UUID.randomUUID();
        jdbc.update("""
                insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, criticality)
                values (?, now(), now(), ?, ?, 'Press', 'HIGH')""",
                equipment, organization, "PRS-" + equipment.toString().substring(0, 8).toUpperCase());
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                                        equipment_id, priority)
                values (?, now(), now(), ?, 1, 'Repair', 'CORRECTIVE', 'MANUAL', ?, 'LOW')""",
                id, organization, equipment);
        return id;
    }

    @Test
    void assessingAWorkOrderPublishesPriorityUpdated(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> engine.assessWorkOrder(workOrder,
                            new PriorityFactors(5, 4, 4, 3, 5), AssessmentCause.WORK_ORDER_CREATED));
                })
                .andWaitForEventOfType(PriorityUpdated.class)
                .matching(event -> event.workOrderId().equals(workOrder))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.assessmentId()).isNotNull();
                    assertThat(event.previousPriority()).isNull();
                    assertThat(event.priority()).isEqualTo(WorkOrderPriority.HIGH);
                    assertThat(event.score()).isEqualByComparingTo("4.05");
                    assertThat(event.algorithmVersion()).isEqualTo("PRI-1.0");
                    assertThat(event.applied()).isTrue();
                });
        then(workOrders).should().applyCalculated(eq(workOrder), eq(WorkOrderPriority.HIGH),
                eq(new BigDecimal("4.05")));
    }

    @Test
    void everyCalculationIsStoredAndKnowsTheOneBefore(ApplicationEvents events) {
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, new PriorityFactors(5, 4, 4, 3, 5),
                AssessmentCause.WORK_ORDER_CREATED));
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, new PriorityFactors(5, 4, 4, 5, 5),
                AssessmentCause.ASSESSMENT_CORRECTED));

        assertThat(events.stream(PriorityUpdated.class)).hasSize(2).last().satisfies(event -> {
            assertThat(event.previousPriority()).isEqualTo(WorkOrderPriority.HIGH);
            assertThat(event.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
        });
        assertThat(jdbc.queryForList("""
                select cause, score, score_priority, safety_minimum, priority, rating_safety
                from priority_assessment where organization_id = ? and work_order_id = ? order by created_at, id""",
                organization, workOrder))
                .extracting(row -> row.get("cause") + " " + row.get("score") + " " + row.get("score_priority") + " "
                        + row.get("safety_minimum") + " " + row.get("priority") + " " + row.get("rating_safety"))
                .containsExactly("WORK_ORDER_CREATED 4.05 HIGH null HIGH 3",
                        "ASSESSMENT_CORRECTED 4.55 CRITICAL CRITICAL CRITICAL 5");
    }

    @Test
    void newWeightsGetANewAlgorithmVersionAndOldCalculationsKeepTheirs(ApplicationEvents events) {
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, new PriorityFactors(1, 1, 2, 1, 1),
                AssessmentCause.WORK_ORDER_CREATED));
        given(settings.priorityWeights()).willReturn(weights("0.10", "0.30", "0.20", "0.30", "0.10"));
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, new PriorityFactors(1, 1, 2, 1, 1),
                AssessmentCause.ASSESSMENT_CORRECTED));
        given(settings.priorityWeights()).willReturn(weights("0.20", "0.25", "0.20", "0.25", "0.10"));
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, new PriorityFactors(1, 1, 2, 1, 1),
                AssessmentCause.ASSESSMENT_CORRECTED));

        assertThat(events.stream(PriorityUpdated.class).map(PriorityUpdated::algorithmVersion))
                .containsExactly("PRI-1.0", "PRI-1.1", "PRI-1.0");
    }

    @Test
    void calculatingWithoutStoringUsesTheOrganizationWeights(ApplicationEvents events) {
        PriorityCalculation result = TenantContext.callAs(organization,
                () -> engine.calculate(new PriorityFactors(3, 2, 2, 5, 3)));

        assertThat(result.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
        assertThat(result.algorithmVersion()).isNull();
        assertThat(events.stream(PriorityUpdated.class)).isEmpty();
    }

    @Test
    void stoppedEquipmentRaisesTheUrgencyOfItsUnfinishedOrders(Scenario scenario) {
        UUID equipment = equipmentOf(workOrder);
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, new PriorityFactors(4, 4, 4, 3, 3),
                AssessmentCause.WORK_ORDER_CREATED));
        given(unfinished.forEquipment(equipment)).willReturn(
                List.of(new UnfinishedWorkOrder(workOrder, equipment, WorkOrderType.CORRECTIVE, null)));

        scenario.publish(new EquipmentStatusChanged(UUID.randomUUID(), organization, equipment, "PRS-01",
                        EquipmentStatus.RUNNING, EquipmentStatus.STOPPED, UUID.randomUUID(), "Hydraulic leak"))
                .andWaitForStateChange(this::causes, causes -> causes.size() == 2)
                .andVerify(causes -> assertThat(causes)
                        .containsExactly("WORK_ORDER_CREATED 44433", "EQUIPMENT_STATUS_CHANGED 44435"));
    }

    @Test
    void aNewCriticalityIsUsedForTheUnfinishedOrders(Scenario scenario) {
        UUID equipment = equipmentOf(workOrder);
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, new PriorityFactors(4, 2, 2, 2, 3),
                AssessmentCause.WORK_ORDER_CREATED));
        given(unfinished.forEquipment(equipment)).willReturn(
                List.of(new UnfinishedWorkOrder(workOrder, equipment, WorkOrderType.CORRECTIVE, null)));

        scenario.publish(new EquipmentCriticalityChanged(UUID.randomUUID(), organization, equipment, "PRS-01",
                        Criticality.HIGH, Criticality.CRITICAL, UUID.randomUUID()))
                .andWaitForStateChange(this::causes, causes -> causes.size() == 2)
                .andVerify(causes -> assertThat(causes)
                        .containsExactly("WORK_ORDER_CREATED 42223", "CRITICALITY_CHANGED 52223"));
    }
}
