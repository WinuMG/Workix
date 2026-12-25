package com.workix.failureanalysis;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentMaintenance;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.internal.domain.FailureReport.Ratings;
import com.workix.failureanalysis.internal.service.DowntimeService;
import com.workix.failureanalysis.internal.service.FailureReportService;
import com.workix.failureanalysis.internal.service.FailureReportService.ReportInput;
import com.workix.failureanalysis.internal.service.FailureReportService.ReportView;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityFactors;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderIntake;
import com.workix.workorder.WorkOrderIntake.BreakdownOrder;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderStatusChanged;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

/**
 * Module test of failure analysis (US-06.1, US-06.2, US-06.3): reporting a breakdown creates its corrective work order
 * with the priority the engine calculated and publishes {@link FailureReported}; correcting the ratings recalculates the
 * priority, and the report follows its work order. A breakdown that stopped the equipment opens downtime, and
 * completing the work order behind it ends it. The other modules are mocks of their public interfaces. The API rules
 * are in {@code BreakdownReportIT}, {@code FailureReportLifecycleIT} and {@code DowntimeIT}.
 */
@WorkixModuleTest
@RecordApplicationEvents
class FailureAnalysisModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    UserDirectory users;

    @MockitoBean
    EquipmentCatalog equipment;

    @MockitoBean
    WorkOrderIntake intake;

    @MockitoBean
    WorkOrderDirectory workOrders;

    @MockitoBean
    PriorityEngine engine;

    @MockitoBean
    OrganizationSettingsLookup settings;

    @MockitoBean
    EquipmentMaintenance maintenance;

    @Autowired
    DowntimeService downtime;

    @Autowired
    FailureReportService reports;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID supervisor;
    UUID press;
    UUID workOrder;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        supervisor = row("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ? || '@example.com', 'not-a-hash', 'Sam Supervisor')""");
        press = row("""
                insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, criticality)
                values (?, now(), now(), ?, 'PRS-' || upper(substr(?, 1, 8)), 'Press', 'CRITICAL')""");
        workOrder = UUID.randomUUID();
        jdbc.update("""
                insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                                        equipment_id, priority)
                values (?, now(), now(), ?, 1, 'Repair', 'CORRECTIVE', 'MANUAL', ?, 'HIGH')""",
                workOrder, organization, press);

        CurrentUser user = new CurrentUser(supervisor, organization, "sam@example.com",
                EnumSet.allOf(Permission.class));
        given(currentUser.require()).willReturn(user);
        given(currentUser.current()).willReturn(Optional.of(user));
        given(users.findUsers(anyCollection())).willReturn(Map.of());
        given(equipment.find(press)).willReturn(Optional.of(
                new EquipmentSummary(press, "PRS-01", "Press", EquipmentStatus.RUNNING, Criticality.CRITICAL)));
        given(settings.timeZone()).willReturn(ZoneOffset.UTC);
        given(engine.calculate(any())).willAnswer(call -> calculation(call.getArgument(0)));
        given(engine.assessWorkOrder(any(), any(), any())).willAnswer(call -> calculation(call.getArgument(1)));
        given(intake.createCorrective(any())).willReturn(workOrder);
        given(workOrders.find(any())).willReturn(Optional.empty());
    }

    /**
     * Inserts a row the report refers to (the modules that own it are mocked); the SQL takes the id, the
     * organization and the id as text for unique values.
     */
    UUID row(String sql) {
        UUID id = UUID.randomUUID();
        jdbc.update(sql, id, organization, id.toString());
        return id;
    }

    static PriorityCalculation calculation(PriorityFactors factors) {
        return new PriorityCalculation(factors, null, new BigDecimal("4.55"), WorkOrderPriority.CRITICAL, null,
                WorkOrderPriority.CRITICAL, null);
    }

    ReportInput breakdown(boolean stopped) {
        return new ReportInput(press, null, Instant.now().minus(10, ChronoUnit.MINUTES), "Loud knocking\nfrom gearbox",
                stopped, FailureCategory.MECHANICAL, new Ratings(4, 4, 3));
    }

    @Test
    void reportingABreakdownPublishesFailureReported(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> reports.report(breakdown(true)));
                })
                .andWaitForEventOfType(FailureReported.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.failureReportId()).isNotNull();
                    assertThat(event.number()).isEqualTo(1);
                    assertThat(event.equipmentId()).isEqualTo(press);
                    assertThat(event.category()).isEqualTo(FailureCategory.MECHANICAL);
                    assertThat(event.severity()).isEqualTo(4);
                    assertThat(event.productionImpact()).isEqualTo(4);
                    assertThat(event.safetyRisk()).isEqualTo(3);
                    assertThat(event.equipmentStopped()).isTrue();
                    assertThat(event.workOrderId()).isEqualTo(workOrder);
                    assertThat(event.reportedBy()).isEqualTo(supervisor);
                });
    }

    /** The corrective work order is now in this status, as its directory would answer. */
    void workOrderIs(WorkOrderStatus status) {
        given(workOrders.find(workOrder)).willReturn(Optional.of(
                new WorkOrderSummary(workOrder, 1, "WO-000001", status, WorkOrderPriority.HIGH, null, press,
                        null)));
    }

    WorkOrderStatusChanged moved(WorkOrderStatus from, WorkOrderStatus to) {
        return new WorkOrderStatusChanged(UUID.randomUUID(), organization, workOrder, from, to, supervisor, null,
                Instant.now());
    }

    @Test
    void theReportFollowsItsWorkOrderAndAnnouncesIt(Scenario scenario) {
        UUID report = TenantContext.callAs(organization, () -> reports.report(breakdown(true))).report().getId();
        workOrderIs(WorkOrderStatus.IN_PROGRESS);

        scenario.publish(moved(WorkOrderStatus.ASSIGNED, WorkOrderStatus.IN_PROGRESS))
                .andWaitForEventOfType(FailureReportStatusChanged.class)
                .matching(event -> event.failureReportId().equals(report))
                .toArriveAndVerify(event -> {
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.number()).isEqualTo(1);
                    assertThat(event.previousStatus()).isEqualTo(FailureReportStatus.REPORTED);
                    assertThat(event.newStatus()).isEqualTo(FailureReportStatus.IN_REPAIR);
                    assertThat(event.workOrderId()).isEqualTo(workOrder);
                    assertThat(event.changedBy()).isEqualTo(supervisor);
                });
    }

    @Test
    void eventsThatArriveTwiceOrLateDoNotMoveTheReportBack(ApplicationEvents events) {
        UUID report = TenantContext.callAs(organization, () -> reports.report(breakdown(true))).report().getId();
        workOrderIs(WorkOrderStatus.COMPLETED);

        // Completed, delivered twice; then "started", which happened before it.
        for (int delivery = 0; delivery < 3; delivery++) {
            TenantContext.runAs(organization, () -> reports.followWorkOrder(workOrder, supervisor));
        }

        assertThat(TenantContext.callAs(organization, () -> reports.get(report)).report().getStatus())
                .isEqualTo(FailureReportStatus.RESOLVED);
        assertThat(events.stream(FailureReportStatusChanged.class)).hasSize(1);
    }

    @Test
    void workOrdersWithoutAFailureReportAreIgnored(ApplicationEvents events) {
        TenantContext.runAs(organization, () -> reports.followWorkOrder(UUID.randomUUID(), supervisor));

        assertThat(events.stream(FailureReportStatusChanged.class)).isEmpty();
    }

    @Test
    void theCorrectiveOrderGetsThePriorityCalculatedFromTheReport() {
        ReportView view = TenantContext.callAs(organization, () -> reports.report(breakdown(true)));

        ArgumentCaptor<BreakdownOrder> order = ArgumentCaptor.forClass(BreakdownOrder.class);
        then(intake).should().createCorrective(order.capture());
        assertThat(order.getValue().failureReportId()).isEqualTo(view.report().getId());
        assertThat(order.getValue().priority()).isEqualTo(WorkOrderPriority.CRITICAL);
        assertThat(order.getValue().title()).isEqualTo("Mechanical breakdown on PRS-01: Loud knocking");
        assertThat(order.getValue().description()).contains("FR-000001", "The equipment stopped.", "from gearbox");
        // C = 5 (critical equipment), S = 4, I = 4, R = 3, U = 5 (stopped).
        PriorityFactors expected = new PriorityFactors(5, 4, 4, 3, 5);
        then(engine).should().calculate(expected);
        then(engine).should().assessWorkOrder(workOrder, expected, AssessmentCause.WORK_ORDER_CREATED);
        assertThat(view.report().getWorkOrderId()).isEqualTo(workOrder);
    }

    @Test
    void correctingTheRatingsRecalculatesButConfirmingThemDoesNot(ApplicationEvents events) {
        ReportView view = TenantContext.callAs(organization, () -> reports.report(breakdown(false)));
        UUID id = view.report().getId();

        ReportView confirmed = TenantContext.callAs(organization,
                () -> reports.assess(id, view.report().getVersion(), new Ratings(4, 4, 3)));
        then(engine).should(never()).assessWorkOrder(any(), any(), eq(AssessmentCause.ASSESSMENT_CORRECTED));
        assertThat(confirmed.report().getAssessmentConfirmedBy()).isEqualTo(supervisor);

        TenantContext.runAs(organization,
                () -> reports.assess(id, confirmed.report().getVersion(), new Ratings(4, 4, 5)));
        // Running equipment: U = 3.
        then(engine).should().assessWorkOrder(workOrder, new PriorityFactors(5, 4, 4, 5, 3),
                AssessmentCause.ASSESSMENT_CORRECTED);
        assertThat(events.stream(FailureReported.class)).hasSize(1);
    }

    long downtimeOf(UUID equipmentId) {
        return jdbc.queryForObject("select count(*) from downtime_event where equipment_id = ?", Long.class,
                equipmentId);
    }

    @Test
    void aBreakdownThatStoppedTheEquipmentOpensDowntimeOnce(Scenario scenario, ApplicationEvents events) {
        scenario.stimulate((tx, published) -> {
                    return TenantContext.callAs(organization, () -> reports.report(breakdown(true)));
                })
                .andWaitForStateChange(() -> downtimeOf(press), count -> count > 0)
                .andVerify(count -> assertThat(count).isOne());

        then(maintenance).should().stop(press, "Breakdown FR-000001");
        Map<String, Object> row = jdbc.queryForMap("""
                select reason, production_impact, source, work_order_id, ended_at from downtime_event
                where equipment_id = ?""", press);
        assertThat(row).containsEntry("reason", "BREAKDOWN").containsEntry("production_impact", "STOPPED")
                .containsEntry("source", "BREAKDOWN").containsEntry("work_order_id", workOrder)
                .containsEntry("ended_at", null);

        // Delivered again (after a failure or a restart): nothing new.
        FailureReported reported = events.stream(FailureReported.class).findFirst().orElseThrow();
        TenantContext.runAs(organization, () -> downtime.openForBreakdown(reported));
        assertThat(downtimeOf(press)).isOne();
    }

    @Test
    void completingTheWorkOrderEndsItsDowntime(Scenario scenario) {
        Instant completedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        jdbc.update("""
                insert into downtime_event (id, created_at, updated_at, organization_id, equipment_id, started_at,
                                            reason, production_impact, source, work_order_id)
                values (?, now(), now(), ?, ?, ?, 'BREAKDOWN', 'STOPPED', 'MANUAL', ?)""",
                UUID.randomUUID(), organization, press, Timestamp.from(completedAt.minusSeconds(3600)),
                workOrder);

        scenario.publish(new WorkOrderStatusChanged(UUID.randomUUID(), organization, workOrder,
                        WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.COMPLETED, supervisor, null, completedAt))
                .andWaitForStateChange(() -> jdbc.queryForObject(
                        "select ended_at from downtime_event where work_order_id = ?", Timestamp.class,
                        workOrder), endedAt -> endedAt != null)
                .andVerify(endedAt -> assertThat(endedAt.toInstant()).isEqualTo(completedAt));

        then(maintenance).should().resume(press, "Repair completed");
    }
}
