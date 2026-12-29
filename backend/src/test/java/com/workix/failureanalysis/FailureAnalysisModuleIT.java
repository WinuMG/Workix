package com.workix.failureanalysis;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentMaintenance;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.internal.domain.FailureReport.Ratings;
import com.workix.failureanalysis.internal.domain.Investigation.Why;
import com.workix.failureanalysis.internal.service.CapaService;
import com.workix.failureanalysis.internal.service.CapaService.ActionInput;
import com.workix.failureanalysis.internal.service.DowntimeService;
import com.workix.failureanalysis.internal.service.EffectivenessService;
import com.workix.failureanalysis.internal.service.InvestigationService;
import com.workix.failureanalysis.internal.service.InvestigationService.InvestigationView;
import com.workix.failureanalysis.internal.service.FailureReportService;
import com.workix.failureanalysis.internal.service.FishboneService;
import com.workix.failureanalysis.internal.service.FailureReportService.ReportInput;
import com.workix.failureanalysis.internal.service.FailureReportService.ReportView;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.OrganizationDirectory;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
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
 * <p>
 * Failure investigations (US-10.1 to US-10.4): a repeat failure opens an investigation and publishes
 * {@link RepeatFailureDetected}; assigning, completing and reopening an investigation and assigning and verifying its
 * actions publish their events. The rules are in {@code InvestigationIT}, {@code RepeatFailureIT} and {@code CapaIT}.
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

    /** For the scheduled job; the tests call its service directly. */
    @MockitoBean
    OrganizationDirectory organizations;

    @MockitoBean
    EquipmentMaintenance maintenance;

    @Autowired
    DowntimeService downtime;

    @Autowired
    FailureReportService reports;

    @Autowired
    InvestigationService investigations;

    @Autowired
    CapaService actions;

    @Autowired
    EffectivenessService effectiveness;

    @Autowired
    FishboneService fishbone;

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
        given(settings.repeatFailureThreshold()).willReturn(3);
        given(settings.repeatFailureWindowDays()).willReturn(30);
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
                        null, null, null)));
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

    /** Each report gets a corrective work order of its own, as the work order module would create. */
    void newWorkOrderPerReport() {
        given(intake.createCorrective(any())).willAnswer(call -> {
            UUID id = UUID.randomUUID();
            jdbc.update("""
                    insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                                            equipment_id, priority)
                    values (?, now(), now(), ?, (select coalesce(max(number), 0) + 1 from work_order
                                                 where organization_id = ?), 'Repair', 'CORRECTIVE', 'MANUAL', ?,
                            'HIGH')""", id, organization, organization, press);
            return id;
        });
    }

    ReportInput minorBreakdown() {
        return new ReportInput(press, null, Instant.now().minus(10, ChronoUnit.MINUTES), "Belt slipping", false,
                FailureCategory.MECHANICAL, new Ratings(2, 2, 2));
    }

    @Test
    void theThirdFailureOfAKindRaisesARepeatFailure(Scenario scenario) {
        newWorkOrderPerReport();
        TenantContext.runAs(organization, () -> reports.report(minorBreakdown()));
        TenantContext.runAs(organization, () -> reports.report(minorBreakdown()));

        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> reports.report(minorBreakdown()));
                })
                .andWaitForEventOfType(RepeatFailureDetected.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.investigationId()).isNotNull();
                    assertThat(event.equipmentId()).isEqualTo(press);
                    assertThat(event.category()).isEqualTo(FailureCategory.MECHANICAL);
                    assertThat(event.failureCount()).isEqualTo(3);
                    assertThat(event.threshold()).isEqualTo(3);
                    assertThat(event.windowDays()).isEqualTo(30);
                });
    }

    @Test
    void reviewingAFishboneCauseAnnouncesItsNewStatusOnce(ApplicationEvents events) {
        UUID report = TenantContext.callAs(organization, () -> reports.report(breakdown(false))).report().getId();
        UUID id = jdbc.queryForObject("select id from investigation where failure_report_id = ?", UUID.class, report);
        UUID cause = TenantContext.callAs(organization,
                () -> fishbone.add(id, RootCauseCategory.MACHINE, "Worn bearing")).cause().getId();
        assertThat(events.stream(InvestigationCauseReviewed.class)).isEmpty();

        TenantContext.runAs(organization, () -> fishbone.review(cause, 0, CauseStatus.CONFIRMED, null));
        // Only the note changes: not a new status.
        TenantContext.runAs(organization, () -> fishbone.review(cause, 1, CauseStatus.CONFIRMED, "Play of 2 mm"));

        assertThat(events.stream(InvestigationCauseReviewed.class)).singleElement().satisfies(event -> {
            assertThat(event.investigationId()).isEqualTo(id);
            assertThat(event.causeId()).isEqualTo(cause);
            assertThat(event.heading()).isEqualTo(RootCauseCategory.MACHINE);
            assertThat(event.previousStatus()).isEqualTo(CauseStatus.POSSIBLE);
            assertThat(event.newStatus()).isEqualTo(CauseStatus.CONFIRMED);
            assertThat(event.reviewedBy()).isEqualTo(supervisor);
        });
    }

    @Test
    void anInvestigationAnnouncesEachStepOfItsLife(ApplicationEvents events) {
        given(users.findUsers(anyCollection())).willReturn(Map.of(supervisor, new UserSummary(supervisor,
                "Sam Supervisor", "sam@example.com", true, EnumSet.of(Permission.FAILURE_READ))));
        UUID report = TenantContext.callAs(organization, () -> reports.report(breakdown(false))).report().getId();
        UUID id = jdbc.queryForObject("select id from investigation where failure_report_id = ?", UUID.class, report);
        LocalDate due = LocalDate.now(ZoneOffset.UTC).plusDays(7);

        InvestigationView assigned = TenantContext.callAs(organization,
                () -> investigations.assign(id, 0, supervisor, due));
        UUID action = TenantContext.callAs(organization, () -> actions.add(id,
                new ActionInput(CapaActionType.CORRECTIVE, "Replace the gearbox seal", supervisor, due)))
                .action().getId();
        InvestigationView chained = TenantContext.callAs(organization, () -> investigations.saveWhys(id,
                assigned.investigation().getVersion(), List.of(new Why("Why did it knock?", "Worn bearing")), 0));
        TenantContext.runAs(organization, () -> actions.done(action, 0, "Seal replaced"));
        TenantContext.runAs(organization, () -> investigations.complete(id, chained.investigation().getVersion(),
                RootCauseCategory.MACHINE, null));
        TenantContext.runAs(organization, () -> actions.verify(action, 1, false, "Leaks again"));

        assertThat(assigned.investigation().getInvestigatorId()).isEqualTo(supervisor);
        assertThat(events.stream(InvestigationAssigned.class)).singleElement()
                .satisfies(event -> assertThat(event.investigatorId()).isEqualTo(supervisor));
        assertThat(events.stream(CapaActionAssigned.class)).singleElement()
                .satisfies(event -> assertThat(event.ownerId()).isEqualTo(supervisor));
        assertThat(events.stream(InvestigationCompleted.class)).singleElement()
                .satisfies(event -> assertThat(event.failureReportIds()).containsExactly(report));
        assertThat(events.stream(CapaActionVerified.class)).singleElement()
                .satisfies(event -> assertThat(event.effective()).isFalse());
        assertThat(events.stream(InvestigationReopened.class)).singleElement()
                .satisfies(event -> assertThat(event.capaActionId()).isEqualTo(action));
    }

    /** An investigation that was completed 40 days ago; no failure is reported since. */
    UUID completedLongAgo() {
        given(users.findUsers(anyCollection())).willReturn(Map.of(supervisor, new UserSummary(supervisor,
                "Sam Supervisor", "sam@example.com", true, EnumSet.of(Permission.FAILURE_READ))));
        newWorkOrderPerReport();
        UUID report = TenantContext.callAs(organization, () -> reports.report(breakdown(false))).report().getId();
        UUID id = jdbc.queryForObject("select id from investigation where failure_report_id = ?", UUID.class, report);
        UUID action = TenantContext.callAs(organization, () -> actions.add(id, new ActionInput(
                CapaActionType.CORRECTIVE, "Replace the gearbox seal", supervisor,
                LocalDate.now(ZoneOffset.UTC).plusDays(7)))).action().getId();
        TenantContext.runAs(organization, () -> actions.done(action, 0, null));
        long version = TenantContext.callAs(organization, () -> investigations.get(id)).investigation().getVersion();
        InvestigationView chained = TenantContext.callAs(organization, () -> investigations.saveWhys(id, version,
                List.of(new Why("Why did it knock?", "Worn bearing")), 0));
        TenantContext.runAs(organization, () -> investigations.complete(id, chained.investigation().getVersion(),
                RootCauseCategory.MACHINE, null));
        Timestamp longAgo = Timestamp.from(Instant.now().minus(40, ChronoUnit.DAYS));
        jdbc.update("update investigation set completed_at = ? where id = ?", longAgo, id);
        jdbc.update("update failure_report set failed_at = ? where id = ?",
                Timestamp.from(longAgo.toInstant().minus(1, ChronoUnit.DAYS)), report);
        return id;
    }

    @Test
    void aSimilarFailureAfterCompletionIsAnnouncedAndReopensTheInvestigation(ApplicationEvents events) {
        UUID id = completedLongAgo();
        UUID again = TenantContext.callAs(organization, () -> reports.report(minorBreakdown())).report().getId();

        TenantContext.runAs(organization, () -> effectiveness.checkDue());

        assertThat(events.stream(InvestigationEffectivenessChecked.class)).singleElement().satisfies(event -> {
            assertThat(event.organizationId()).isEqualTo(organization);
            assertThat(event.investigationId()).isEqualTo(id);
            assertThat(event.outcome()).isEqualTo(EffectivenessOutcome.RECURRED);
            assertThat(event.failureReportId()).isEqualTo(again);
        });
        assertThat(events.stream(InvestigationReopened.class)).singleElement().satisfies(event -> {
            assertThat(event.reopenedBy()).isNull();
            assertThat(event.capaActionId()).isNull();
            assertThat(event.reason()).contains("FR-000002");
        });
    }
}
