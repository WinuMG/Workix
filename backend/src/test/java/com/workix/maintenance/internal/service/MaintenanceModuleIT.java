package com.workix.maintenance.internal.service;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;
import com.workix.maintenance.MaintenanceErrorCode;
import com.workix.maintenance.MaintenanceScheduleChanged;
import com.workix.maintenance.MaintenanceScheduleChanged.Change;
import com.workix.maintenance.internal.service.MaintenanceScheduleService.ScheduleInput;
import com.workix.organization.OrganizationDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityFactors;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.MutableClock;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.MaintenanceCompleted;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderIntake;
import com.workix.workorder.WorkOrderIntake.PreventiveOrder;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderSource;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

/**
 * Module test of preventive maintenance (US-08.1, US-08.2) against the database, with the other modules mocked:
 * schedules announce {@link MaintenanceScheduleChanged}; the daily job creates each due schedule's work order once,
 * lead-time days ahead and at 01:00 factory time, with the checklist copied and the preventive priority defaults;
 * {@link MaintenanceCompleted} sets the next due date once; retired equipment ({@link EquipmentStatusChanged}) pauses
 * its schedules.
 */
@WorkixModuleTest
@RecordApplicationEvents
class MaintenanceModuleIT {

    /** Factory time is Colombo (UTC+05:30); the test starts on 2026-11-03 at 02:00 local time. */
    static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");
    static final Instant NOW = Instant.parse("2026-11-02T20:30:00Z");
    static final LocalDate TODAY = LocalDate.of(2026, 11, 3);

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(NOW);
        }
    }

    @MockitoBean
    OrganizationSettingsLookup settings;

    @MockitoBean
    OrganizationDirectory organizations;

    @MockitoBean
    EquipmentCatalog equipment;

    @MockitoBean
    WorkOrderIntake intake;

    @MockitoBean
    WorkOrderDirectory workOrders;

    @MockitoBean
    PriorityEngine priorityEngine;

    @MockitoBean
    CurrentUserProvider currentUser;

    @Autowired
    MaintenanceScheduleService schedules;

    @Autowired
    PreventiveWorkOrderService preventive;

    @Autowired
    MutableClock clock;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID manager;
    UUID press;
    UUID workOrder;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        clock.set(NOW);
        manager = UUID.randomUUID();
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ?, 'x', 'Mia Manager')""",
                manager, organization, "manager-" + manager + "@example.com");
        press = UUID.randomUUID();
        jdbc.update("""
                insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, criticality)
                values (?, now(), now(), ?, ?, 'Press', 'HIGH')""",
                press, organization, "PRS-" + press.toString().substring(0, 8).toUpperCase());
        given(settings.timeZone()).willReturn(COLOMBO);
        given(settings.pmLeadTimeDays()).willReturn(7);
        given(settings.pmGracePeriodDays()).willReturn(0);
        given(organizations.organizationIds()).willReturn(List.of(organization));
        given(currentUser.require()).willReturn(new CurrentUser(manager, organization, "manager@example.com",
                EnumSet.of(Permission.MAINTENANCE_PLAN_MANAGE)));
        given(equipment.find(press)).willReturn(Optional.of(new EquipmentSummary(press, "PRS-01", "Press",
                EquipmentStatus.RUNNING, Criticality.HIGH)));
        workOrder = UUID.randomUUID();
        given(intake.createPreventive(any())).willReturn(workOrder);
        given(priorityEngine.calculate(any())).willAnswer(call -> new PriorityCalculation(call.getArgument(0),
                null, new BigDecimal("2.10"), WorkOrderPriority.LOW, null, WorkOrderPriority.LOW, null));
        given(workOrders.find(workOrder)).willReturn(Optional.of(summary(WorkOrderStatus.OPEN)));
    }

    WorkOrderSummary summary(WorkOrderStatus status) {
        return new WorkOrderSummary(workOrder, 7, "WO-000007", status, WorkOrderPriority.LOW,
                new BigDecimal("2.10"), press, null);
    }

    ScheduleInput input(LocalDate due, DueBasis basis, boolean lineShutdown) {
        return new ScheduleInput("Lubricate main bearings", "Use grease EP2", 30, IntervalUnit.DAYS, basis, due,
                null, null, lineShutdown, List.of("Clean nipples", "Grease bearings"));
    }

    UUID schedule(LocalDate due, DueBasis basis, boolean lineShutdown) {
        return TenantContext.callAs(organization, () -> schedules.create(press, input(due, basis, lineShutdown)))
                .schedule().getId();
    }

    int runJob() {
        return TenantContext.callAs(organization, () -> preventive.createDueWorkOrders());
    }

    long version(UUID schedule) {
        return jdbc.queryForObject("select version from maintenance_schedule where id = ?", Long.class, schedule);
    }

    LocalDate nextDue(UUID schedule) {
        return jdbc.queryForObject("select next_due_date from maintenance_schedule where id = ?", LocalDate.class,
                schedule);
    }

    @Test
    void creatingAScheduleAnnouncesItWithTheOrganizationDefaults(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization,
                            () -> schedules.create(press, input(TODAY.plusDays(20), null, false)));
                })
                .andWaitForEventOfType(MaintenanceScheduleChanged.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.change()).isEqualTo(Change.CREATED);
                    assertThat(event.equipmentId()).isEqualTo(press);
                    assertThat(event.nextDueDate()).isEqualTo(TODAY.plusDays(20));
                    assertThat(event.changedBy()).isEqualTo(manager);
                });
        assertThat(jdbc.queryForObject("""
                select lead_time_days || ' ' || grace_period_days || ' ' || due_basis from maintenance_schedule
                where organization_id = ?""", String.class, organization)).isEqualTo("7 0 FLOATING");
    }

    @Test
    void retiredEquipmentCannotBeScheduled() {
        given(equipment.find(press)).willReturn(Optional.of(new EquipmentSummary(press, "PRS-01", "Press",
                EquipmentStatus.RETIRED, Criticality.HIGH)));

        assertThatThrownBy(() -> schedule(TODAY.plusDays(20), null, false))
                .isInstanceOfSatisfying(BusinessRuleException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(MaintenanceErrorCode.EQUIPMENT_RETIRED));
    }

    @Test
    void theJobCreatesTheWorkOrderLeadTimeDaysAheadOnceWithTheChecklistAndPreventiveRatings() {
        UUID due = schedule(TODAY.plusDays(7), null, false);
        UUID later = schedule(TODAY.plusDays(8), null, false);

        assertThat(runJob()).isOne();
        // A second run the same day creates nothing: the order exists.
        assertThat(runJob()).isZero();

        ArgumentCaptor<PreventiveOrder> order = ArgumentCaptor.forClass(PreventiveOrder.class);
        then(intake).should(times(1)).createPreventive(order.capture());
        assertThat(order.getValue().scheduleId()).isEqualTo(due);
        assertThat(order.getValue().equipmentId()).isEqualTo(press);
        assertThat(order.getValue().title()).isEqualTo("Lubricate main bearings");
        assertThat(order.getValue().maintenanceInstructions()).isEqualTo("Use grease EP2");
        assertThat(order.getValue().dueDate()).isEqualTo(TODAY.plusDays(7));
        assertThat(order.getValue().tasks()).containsExactly("Clean nipples", "Grease bearings");
        assertThat(order.getValue().priority()).isEqualTo(WorkOrderPriority.LOW);
        // C 4 (high), S 1, I 2, R 1, U 2 (due within 7 days).
        then(priorityEngine).should().assessWorkOrder(workOrder, new PriorityFactors(4, 1, 2, 1, 2),
                AssessmentCause.WORK_ORDER_CREATED);
        assertThat(jdbc.queryForObject("select current_work_order_id from maintenance_schedule where id = ?",
                UUID.class, due)).isEqualTo(workOrder);
        assertThat(jdbc.queryForObject("select current_work_order_id from maintenance_schedule where id = ?",
                UUID.class, later)).isNull();
    }

    @Test
    void aLineShutdownRaisesTheImpact() {
        schedule(TODAY.plusDays(30), null, true);
        clock.set(NOW.plus(java.time.Duration.ofDays(23)));

        runJob();

        // C 4, S 1, I 4 (line shutdown), R 1, U 2.
        then(priorityEngine).should().assessWorkOrder(workOrder, new PriorityFactors(4, 1, 4, 1, 2),
                AssessmentCause.WORK_ORDER_CREATED);
    }

    @Test
    void nothingIsCreatedBefore0100FactoryTime() {
        schedule(TODAY, null, false);
        // 2026-11-03 00:30 in Colombo.
        clock.set(Instant.parse("2026-11-02T19:00:00Z"));

        assertThat(runJob()).isZero();
        then(intake).should(never()).createPreventive(any());
    }

    @Test
    void aCancelledOrderIsReplacedButAClosedOneWaitsForItsSchedule() {
        schedule(TODAY, null, false);
        runJob();

        given(workOrders.find(workOrder)).willReturn(Optional.of(summary(WorkOrderStatus.CLOSED)));
        assertThat(runJob()).isZero();

        given(workOrders.find(workOrder)).willReturn(Optional.of(summary(WorkOrderStatus.CANCELLED)));
        assertThat(runJob()).isOne();
    }

    @Test
    void pausedSchedulesAndRetiredEquipmentGetNoWorkOrder() {
        UUID paused = schedule(TODAY, null, false);
        TenantContext.runAs(organization, () -> schedules.pause(paused, version(paused)));
        assertThat(runJob()).isZero();

        TenantContext.runAs(organization, () -> schedules.resume(paused, version(paused)));
        given(equipment.find(press)).willReturn(Optional.of(new EquipmentSummary(press, "PRS-01", "Press",
                EquipmentStatus.RETIRED, Criticality.HIGH)));
        assertThat(runJob()).isZero();
        then(intake).should(never()).createPreventive(any());
    }

    @Test
    void creatingTheWorkOrderNowKeepsTheOneOpenOrderRule() {
        UUID id = schedule(TODAY.plusDays(60), null, false);

        TenantContext.runAs(organization, () -> schedules.createWorkOrderNow(id));

        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> schedules.createWorkOrderNow(id)))
                .isInstanceOfSatisfying(BusinessRuleException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(MaintenanceErrorCode.WORK_ORDER_ALREADY_OPEN));
        then(intake).should(times(1)).createPreventive(any());
        // The daily job sees the order too.
        clock.set(NOW.plus(java.time.Duration.ofDays(55)));
        assertThat(runJob()).isZero();
    }

    MaintenanceCompleted closed(UUID schedule, Instant completedAt) {
        return new MaintenanceCompleted(UUID.randomUUID(), organization, workOrder, 7, WorkOrderType.PREVENTIVE,
                WorkOrderSource.SCHEDULE, press, schedule, null, completedAt, completedAt.plusSeconds(3600),
                manager);
    }

    @Test
    void closingTheOrderSetsTheNextDueDateFromTheCompletionDay(Scenario scenario) {
        UUID id = schedule(TODAY, null, false);
        runJob();

        // Completed on 2026-11-05 Colombo time (late on the 4th in UTC).
        scenario.publish(closed(id, Instant.parse("2026-11-04T20:00:00Z")))
                .andWaitForStateChange(() -> nextDue(id), due -> !due.equals(TODAY))
                .andVerify(due -> assertThat(due).isEqualTo(LocalDate.of(2026, 12, 5)));
        assertThat(jdbc.queryForObject("select current_work_order_id from maintenance_schedule where id = ?",
                UUID.class, id)).isNull();
    }

    @Test
    void aFixedScheduleKeepsItsCalendarAndARepeatedClosingChangesNothing(ApplicationEvents events) {
        UUID id = schedule(TODAY, DueBasis.FIXED, false);
        runJob();
        MaintenanceCompleted event = closed(id, Instant.parse("2026-11-20T06:00:00Z"));

        TenantContext.runAs(organization, () -> preventive.workOrderClosed(id, workOrder, event.completedAt()));
        TenantContext.runAs(organization, () -> preventive.workOrderClosed(id, workOrder, event.completedAt()));

        assertThat(nextDue(id)).isEqualTo(TODAY.plusDays(30));
        assertThat(events.stream(MaintenanceScheduleChanged.class)
                .filter(changed -> changed.change() == Change.COMPLETED)).singleElement()
                .satisfies(changed -> {
                    assertThat(changed.previousDueDate()).isEqualTo(TODAY);
                    assertThat(changed.workOrderId()).isEqualTo(workOrder);
                    assertThat(changed.changedBy()).isNull();
                });
    }

    @Test
    void retiringTheEquipmentPausesItsSchedules(Scenario scenario) {
        UUID id = schedule(TODAY.plusDays(20), null, false);

        scenario.publish(new EquipmentStatusChanged(UUID.randomUUID(), organization, press, "PRS-01",
                        EquipmentStatus.RUNNING, EquipmentStatus.RETIRED, manager, "Scrapped"))
                .andWaitForStateChange(() -> jdbc.queryForObject(
                        "select active from maintenance_schedule where id = ?", Boolean.class, id), active -> !active)
                .andVerify(active -> assertThat(active).isFalse());
    }

    @Test
    void theDueListShowsUpcomingAndOverdueSchedulesSoonestFirst() {
        UUID overdue = schedule(TODAY.minusDays(3), null, false);
        UUID soon = schedule(TODAY.plusDays(10), null, false);
        schedule(TODAY.plusDays(90), null, false);

        var due = TenantContext.callAs(organization, () -> schedules.due(30,
                org.springframework.data.domain.PageRequest.of(0, 20,
                        org.springframework.data.domain.Sort.by("nextDueDate"))));

        assertThat(due.getContent()).extracting(view -> view.schedule().getId()).containsExactly(overdue, soon);
        assertThat(due.getContent().getFirst().schedule().isOverdue(TODAY)).isTrue();
    }
}
