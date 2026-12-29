package com.workix.maintenance.internal.service;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentMeters;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.equipment.MeterPoint;
import com.workix.equipment.MeterReadingRecorded;
import com.workix.equipment.MeterTrack;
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
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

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
 * its schedules. Schedules by operating hours (US-08.3) follow the meter readings ({@link MeterReadingRecorded}).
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
    EquipmentMeters meters;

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
                new BigDecimal("2.10"), press, null, null, null);
    }

    ScheduleInput input(LocalDate due, DueBasis basis, boolean lineShutdown) {
        return new ScheduleInput("Lubricate main bearings", "Use grease EP2", 30, IntervalUnit.DAYS, basis, due,
                null, null, null, lineShutdown, List.of("Clean nipples", "Grease bearings"));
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

    // --- Schedules by operating hours (US-08.3) ---------------------------------------------------------------------

    static final Instant TEN_DAYS_AGO = NOW.minus(Duration.ofDays(10));

    /** The readings of the press as the equipment module would give them, whatever the period. */
    void readings(MeterPoint... points) {
        given(settings.workingHours()).willReturn(Arrays.stream(DayOfWeek.values())
                .collect(Collectors.toMap(Function.identity(), day -> new BigDecimal("24"))));
        given(meters.current(press)).willReturn(Optional.of(points[points.length - 1]));
        given(meters.tracks(any(), any(), any())).willReturn(Map.of(press, new MeterTrack(List.of(points))));
    }

    static MeterPoint reading(Instant at, String hours) {
        return new MeterPoint(at, new BigDecimal(hours), new BigDecimal(hours));
    }

    /** Every 500 hours, next due at {@code dueReading}. */
    UUID hoursSchedule(String dueReading) {
        return TenantContext.callAs(organization, () -> schedules.create(press, new ScheduleInput("Change the oil",
                        null, 500, IntervalUnit.HOURS, null, null, new BigDecimal(dueReading), null, null, false,
                        List.of()))).schedule().getId();
    }

    BigDecimal dueHours(UUID schedule) {
        return jdbc.queryForObject("select next_due_hours from maintenance_schedule where id = ?", BigDecimal.class,
                schedule);
    }

    @Test
    void anHoursScheduleGetsItsWorkOrderLeadTimeDaysBeforeTheExpectedDay() {
        // 10 hours a day. Due in 8 days: one day too early for the lead time of 7.
        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1100"));
        UUID id = hoursSchedule("1180");
        assertThat(nextDue(id)).isEqualTo(TODAY.plusDays(8));
        assertThat(runJob()).isZero();

        clock.set(NOW.plus(Duration.ofDays(1)));
        assertThat(runJob()).isOne();
        // One open order per schedule, like for calendar schedules.
        assertThat(runJob()).isZero();

        ArgumentCaptor<PreventiveOrder> order = ArgumentCaptor.forClass(PreventiveOrder.class);
        then(intake).should(times(1)).createPreventive(order.capture());
        assertThat(order.getValue().dueDate()).isEqualTo(TODAY.plusDays(8));
    }

    @Test
    void aNewReadingMovesTheExpectedDay(Scenario scenario) {
        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1100"));
        UUID id = hoursSchedule("1300");
        assertThat(nextDue(id)).isEqualTo(TODAY.plusDays(20));

        // It ran twice as much: 200 hours in ten days.
        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1200"));
        scenario.publish(new MeterReadingRecorded(UUID.randomUUID(), organization, press, "PRS-01", UUID.randomUUID(),
                        NOW, new BigDecimal("1100"), new BigDecimal("1200"), false, manager))
                .andWaitForStateChange(() -> nextDue(id), due -> !due.equals(TODAY.plusDays(20)))
                .andVerify(due -> assertThat(due).isEqualTo(TODAY.plusDays(5)));
        assertThat(dueHours(id)).isEqualByComparingTo("1300");
    }

    @Test
    void theDayOfAScheduleWithAWorkOrderStaysLikeTheOrders() {
        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1100"));
        UUID id = hoursSchedule("1150");
        assertThat(runJob()).isOne();

        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1149"));
        TenantContext.runAs(organization, () -> preventive.meterRead(press));

        assertThat(nextDue(id)).isEqualTo(TODAY.plusDays(5));
    }

    @Test
    void closingTheOrderCountsTheIntervalFromTheReadingRecordedAtTheCompletion() {
        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1100"));
        UUID id = hoursSchedule("1120");
        runJob();

        // Completed today, the meter read half an hour later; the order is closed two days and 20 hours after that.
        Instant readAfterTheWork = NOW.plus(Duration.ofMinutes(30));
        readings(reading(TEN_DAYS_AGO, "1000"), reading(readAfterTheWork, "1130"),
                reading(NOW.plus(Duration.ofDays(2)), "1150"));
        clock.set(NOW.plus(Duration.ofDays(2)));
        TenantContext.runAs(organization, () -> preventive.workOrderClosed(id, workOrder, NOW));

        assertThat(dueHours(id)).isEqualByComparingTo("1630");
        assertThat(jdbc.queryForObject("select last_completed_hours from maintenance_schedule where id = ?",
                BigDecimal.class, id)).isEqualByComparingTo("1130");
        // 150 hours in 12 days, 480 to go: 38.4 days.
        assertThat(nextDue(id)).isEqualTo(TODAY.plusDays(2 + 38));

        // The same closing announced again changes nothing.
        TenantContext.runAs(organization, () -> preventive.workOrderClosed(id, workOrder, NOW));
        assertThat(dueHours(id)).isEqualByComparingTo("1630");
    }

    @Test
    void onceTheHoursAreOverTheScheduleBecomesOverdue() {
        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1100"));

        UUID id = hoursSchedule("1050");

        assertThat(nextDue(id)).isEqualTo(TODAY.minusDays(5));
        assertThat(TenantContext.callAs(organization, () -> schedules.get(id)).schedule().isOverdue(TODAY)).isTrue();
    }

    @Test
    void aReplacedMeterDoesNotMoveTheDuePoint() {
        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1100"));
        UUID id = hoursSchedule("1300");

        // The new meter shows 5, the machine ran 1100 hours in all.
        readings(reading(TEN_DAYS_AGO, "1000"), new MeterPoint(NOW, new BigDecimal("5"), new BigDecimal("1100")));

        var view = TenantContext.callAs(organization, () -> schedules.get(id));
        assertThat(view.nextDueReading()).isEqualByComparingTo("205");
        assertThat(view.remainingHours()).isEqualByComparingTo("200");
    }

    @Test
    void anHoursScheduleBecomesACalendarScheduleAndBack() {
        readings(reading(TEN_DAYS_AGO, "1000"), reading(NOW, "1100"));
        UUID id = hoursSchedule("1300");

        TenantContext.runAs(organization, () -> schedules.update(id, version(id), input(TODAY.plusDays(9), null,
                false)));
        assertThat(dueHours(id)).isNull();
        assertThat(nextDue(id)).isEqualTo(TODAY.plusDays(9));

        TenantContext.runAs(organization, () -> schedules.update(id, version(id), new ScheduleInput("Oil", null, 200,
                IntervalUnit.HOURS, null, null, null, null, null, false, List.of())));
        assertThat(dueHours(id)).isEqualByComparingTo("1300");
    }
}
