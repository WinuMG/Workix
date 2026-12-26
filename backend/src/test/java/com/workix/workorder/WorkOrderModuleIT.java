package com.workix.workorder;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.equipment.EquipmentMaintenance;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.workorder.internal.domain.TaskResult;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.service.WorkOrderLifecycleService;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.StaleVersionException;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.WorkOrderIntake.BreakdownOrder;
import com.workix.workorder.WorkOrderIntake.PreventiveOrder;
import com.workix.workorder.internal.domain.WorkOrderPlan;
import com.workix.workorder.internal.service.WorkOrderService;
import com.workix.workorder.internal.service.WorkOrderService.Assignment;
import com.workix.workorder.internal.service.WorkOrderService.WorkOrderInput;
import com.workix.workorder.internal.service.WorkOrderService.WorkOrderView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

/**
 * Module test of work orders (US-05.1): the module starts on its own (identity and equipment are replaced by mocks of
 * their public interfaces) and publishes {@link WorkOrderCreated}, {@link WorkOrderAssigned} and
 * {@link WorkOrderStatusChanged}, and nothing when a change is refused. Its intake for other modules is idempotent.
 * The API rules are in {@code WorkOrderIT}.
 */
@WorkixModuleTest
@RecordApplicationEvents
class WorkOrderModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    EquipmentCatalog equipment;

    @MockitoBean
    UserDirectory users;

    @MockitoBean
    EquipmentMaintenance equipmentMaintenance;

    @MockitoBean
    OrganizationSettingsLookup settings;

    @Autowired
    WorkOrderLifecycleService lifecycle;

    @Autowired
    WorkOrderService workOrders;

    @Autowired
    WorkOrderIntake intake;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID manager;
    UUID technician;
    UUID helper;
    UUID pump;
    UUID retiredPress;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        manager = user("Maya Manager");
        technician = user("Ravi Technician");
        helper = user("Nimal Helper");
        pump = equipment("PMP", EquipmentStatus.RUNNING);
        retiredPress = equipment("PRS", EquipmentStatus.RETIRED);

        CurrentUser current = new CurrentUser(manager, organization, "manager@example.com",
                EnumSet.allOf(Permission.class));
        given(currentUser.require()).willReturn(current);
        given(currentUser.current()).willReturn(Optional.of(current));
        Map<UUID, UserSummary> people = Map.of(
                manager, new UserSummary(manager, "Maya Manager", "maya@example.com", true,
                        Set.of(Permission.WORK_ORDER_MANAGE)),
                technician, new UserSummary(technician, "Ravi Technician", "ravi@example.com", true,
                        Set.of(Permission.WORK_ORDER_EXECUTE)),
                helper, new UserSummary(helper, "Nimal Helper", "nimal@example.com", true,
                        Set.of(Permission.WORK_ORDER_EXECUTE)));
        given(users.findUsers(anyCollection())).willAnswer(invocation -> {
            Collection<UUID> ids = invocation.getArgument(0);
            return ids.stream().filter(people::containsKey)
                    .collect(Collectors.toMap(Function.identity(), people::get));
        });
        given(equipment.find(any())).willReturn(Optional.empty());
        given(equipment.find(pump)).willReturn(Optional.of(
                new EquipmentSummary(pump, "PMP-1", "Cooling pump", EquipmentStatus.RUNNING, Criticality.HIGH)));
        given(equipment.find(retiredPress)).willReturn(Optional.of(
                new EquipmentSummary(retiredPress, "PRS-1", "Old press", EquipmentStatus.RETIRED,
                        Criticality.LOW)));
        given(settings.timeZone()).willReturn(ZoneOffset.UTC);
    }

    /** The work order tables refer to users and equipment, so the rows must exist (the modules are mocked). */
    UUID user(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ?, 'not-a-hash', ?)""", id, organization, id + "@example.com", name);
        return id;
    }

    UUID equipment(String prefix, EquipmentStatus status) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, criticality,
                                       status, retired_at)
                values (?, now(), now(), ?, ?, 'Test equipment', 'HIGH', ?, ?)""",
                id, organization, prefix + "-" + id.toString().substring(0, 8).toUpperCase(), status.name(),
                status == EquipmentStatus.RETIRED ? java.sql.Timestamp.valueOf("2026-11-01 00:00:00") : null);
        return id;
    }

    WorkOrderInput input(Assignment assignment) {
        return new WorkOrderInput(pump, WorkOrderType.CORRECTIVE, new WorkOrderPlan("Replace seal", null,
                "Close both valves first", WorkOrderPriority.HIGH, LocalDate.of(2026, 11, 9), 90,
                List.of("Close valves", "Replace seal")), assignment);
    }

    @Test
    void creatingAWorkOrderPublishesWorkOrderCreated(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> workOrders.create(input(null)));
                })
                .andWaitForEventOfType(WorkOrderCreated.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.workOrderId()).isNotNull();
                    assertThat(event.number()).isEqualTo(1);
                    assertThat(event.equipmentId()).isEqualTo(pump);
                    assertThat(event.type()).isEqualTo(WorkOrderType.CORRECTIVE);
                    assertThat(event.source()).isEqualTo(WorkOrderSource.MANUAL);
                    assertThat(event.priority()).isEqualTo(WorkOrderPriority.HIGH);
                    assertThat(event.createdBy()).isEqualTo(manager);
                });
    }

    @Test
    void changingThePriorityInThePlanPublishesWorkOrderPriorityChanged(Scenario scenario) {
        WorkOrder order = TenantContext.callAs(organization, () -> workOrders.create(input(null))).workOrder();
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> workOrders.update(order.getId(),
                            order.getVersion(), new WorkOrderPlan("Replace seal", null, null,
                                    WorkOrderPriority.CRITICAL, null, null, List.of())));
                })
                .andWaitForEventOfType(WorkOrderPriorityChanged.class)
                .matching(event -> event.workOrderId().equals(order.getId()))
                .toArriveAndVerify(event -> {
                    assertThat(event.previousPriority()).isEqualTo(WorkOrderPriority.HIGH);
                    assertThat(event.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
                    assertThat(event.changedBy()).isEqualTo(manager);
                });
    }

    @Test
    void assigningPublishesWorkOrderAssignedAndTheStatusChange(Scenario scenario) {
        WorkOrderView open = TenantContext.callAs(organization, () -> workOrders.create(input(null)));
        UUID id = open.workOrder().getId();

        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> workOrders.assign(id,
                            open.workOrder().getVersion(), technician, List.of(helper), "Pump specialist"));
                })
                .andWaitForEventOfType(WorkOrderAssigned.class)
                .matching(event -> event.workOrderId().equals(id))
                .toArriveAndVerify(event -> {
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.leadTechnicianId()).isEqualTo(technician);
                    assertThat(event.helperIds()).containsExactly(helper);
                    assertThat(event.newlyAssignedTechnicianIds()).containsExactlyInAnyOrder(technician, helper);
                    assertThat(event.reassignment()).isFalse();
                    assertThat(event.previousLeadTechnicianId()).isNull();
                    assertThat(event.assignedBy()).isEqualTo(manager);
                    assertThat(event.priority()).isEqualTo(WorkOrderPriority.HIGH);
                });
    }

    @Test
    void theFirstAssignmentIsAStatusChangeAReassignmentIsNot(ApplicationEvents events) {
        WorkOrderView assigned = TenantContext.callAs(organization,
                () -> workOrders.create(input(new Assignment(technician, List.of()))));
        UUID id = assigned.workOrder().getId();

        assertThat(events.stream(WorkOrderStatusChanged.class)).singleElement().satisfies(event -> {
            assertThat(event.workOrderId()).isEqualTo(id);
            assertThat(event.previousStatus()).isEqualTo(WorkOrderStatus.OPEN);
            assertThat(event.newStatus()).isEqualTo(WorkOrderStatus.ASSIGNED);
            assertThat(event.changedBy()).isEqualTo(manager);
        });

        TenantContext.runAs(organization, () -> workOrders.assign(id, assigned.workOrder().getVersion(), helper,
                List.of(), "Ravi is on leave"));

        assertThat(events.stream(WorkOrderStatusChanged.class)).hasSize(1);
        assertThat(events.stream(WorkOrderAssigned.class)).hasSize(2).last().satisfies(event -> {
            assertThat(event.reassignment()).isTrue();
            assertThat(event.leadTechnicianId()).isEqualTo(helper);
            assertThat(event.previousLeadTechnicianId()).isEqualTo(technician);
            assertThat(event.newlyAssignedTechnicianIds()).containsExactly(helper);
        });
    }

    @Test
    void refusedChangesPublishNothing(ApplicationEvents events) {
        WorkOrderView open = TenantContext.callAs(organization, () -> workOrders.create(input(null)));
        long createdEvents = events.stream(WorkOrderCreated.class).count();

        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> workOrders.assign(
                open.workOrder().getId(), open.workOrder().getVersion() + 1, technician, List.of(), null)))
                .isInstanceOf(StaleVersionException.class);
        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> workOrders.create(
                new WorkOrderInput(retiredPress, WorkOrderType.CORRECTIVE, input(null).plan(), null))))
                .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.EQUIPMENT_RETIRED));

        assertThat(events.stream(WorkOrderAssigned.class)).isEmpty();
        assertThat(events.stream(WorkOrderStatusChanged.class)).isEmpty();
        assertThat(events.stream(WorkOrderCreated.class)).hasSize((int) createdEvents);
    }

    @Test
    void aBreakdownGetsOneCorrectiveOrderEvenWhenReportedTwice(ApplicationEvents events) {
        UUID report = UUID.randomUUID();
        BreakdownOrder breakdown = new BreakdownOrder(report, pump, "Pump leaking", "Seal failed",
                WorkOrderPriority.CRITICAL);

        UUID first = TenantContext.callAs(organization, () -> intake.createCorrective(breakdown));
        UUID second = TenantContext.callAs(organization, () -> intake.createCorrective(breakdown));

        assertThat(second).isEqualTo(first);
        assertThat(events.stream(WorkOrderCreated.class)).singleElement().satisfies(event -> {
            assertThat(event.source()).isEqualTo(WorkOrderSource.BREAKDOWN);
            assertThat(event.type()).isEqualTo(WorkOrderType.CORRECTIVE);
            assertThat(event.failureReportId()).isEqualTo(report);
            assertThat(event.createdBy()).isNull();
        });
        WorkOrderView order = TenantContext.callAs(organization, () -> workOrders.get(first));
        assertThat(order.workOrder().getStatus()).isEqualTo(WorkOrderStatus.OPEN);
        assertThat(order.workOrder().getPriority()).isEqualTo(WorkOrderPriority.CRITICAL);
    }

    @Test
    void aScheduleHasOneUnfinishedPreventiveOrderWithItsChecklist() {
        UUID schedule = UUID.randomUUID();
        PreventiveOrder due = new PreventiveOrder(schedule, pump, "Monthly pump service", "Follow the manual",
                WorkOrderPriority.LOW, LocalDate.of(2026, 11, 30), List.of("Grease bearings", "Check seal"));

        UUID first = TenantContext.callAs(organization, () -> intake.createPreventive(due));
        UUID again = TenantContext.callAs(organization, () -> intake.createPreventive(due));

        assertThat(again).isEqualTo(first);
        WorkOrderView order = TenantContext.callAs(organization, () -> workOrders.get(first));
        assertThat(order.workOrder().getType()).isEqualTo(WorkOrderType.PREVENTIVE);
        assertThat(order.workOrder().getScheduleId()).isEqualTo(schedule);
        assertThat(order.workOrder().getDueDate()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(order.workOrder().getTasks()).extracting(task -> task.getDescription())
                .containsExactly("Grease bearings", "Check seal");
    }

    @Test
    void theIntakeRejectsRetiredEquipment() {
        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> intake.createCorrective(
                new BreakdownOrder(UUID.randomUUID(), retiredPress, "Press broken", null, WorkOrderPriority.LOW))))
                .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.EQUIPMENT_RETIRED));
    }

    /** Runs an assigned order through start, checklist, labor and completion, as the manager. */
    WorkOrderView completed() {
        WorkOrderView assigned = TenantContext.callAs(organization,
                () -> workOrders.create(input(new Assignment(technician, List.of()))));
        UUID id = assigned.workOrder().getId();
        return TenantContext.callAs(organization, () -> {
            WorkOrderView started = lifecycle.start(id, assigned.workOrder().getVersion());
            WorkOrderView checked = started;
            for (var task : started.workOrder().getTasks()) {
                checked = lifecycle.recordTaskResult(id, checked.workOrder().getVersion(), task.getId(),
                        TaskResult.DONE, null);
            }
            WorkOrderView logged = lifecycle.addLabor(id, technician, LocalDate.now(ZoneOffset.UTC).minusDays(1),
                    new BigDecimal("1.50"), null);
            return lifecycle.complete(id, logged.workOrder().getVersion(), "Seal replaced", "1 seal kit");
        });
    }

    @Test
    void verifyingPublishesMaintenanceCompleted(Scenario scenario) {
        WorkOrderView done = completed();
        UUID id = done.workOrder().getId();

        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> lifecycle.verify(id,
                            done.workOrder().getVersion()));
                })
                .andWaitForEventOfType(MaintenanceCompleted.class)
                .matching(event -> event.workOrderId().equals(id))
                .toArriveAndVerify(event -> {
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.equipmentId()).isEqualTo(pump);
                    assertThat(event.type()).isEqualTo(WorkOrderType.CORRECTIVE);
                    assertThat(event.source()).isEqualTo(WorkOrderSource.MANUAL);
                    assertThat(event.verifiedBy()).isEqualTo(manager);
                    assertThat(event.completedAt()).isNotNull();
                    assertThat(event.closedAt()).isNotNull();
                });
    }

    @Test
    void everyTransitionPublishesWorkOrderStatusChanged(ApplicationEvents events) {
        WorkOrderView done = completed();

        assertThat(events.stream(WorkOrderStatusChanged.class)
                .filter(event -> event.workOrderId().equals(done.workOrder().getId()))
                .map(event -> event.previousStatus() + ">" + event.newStatus()))
                .containsExactly("OPEN>ASSIGNED", "ASSIGNED>IN_PROGRESS", "IN_PROGRESS>COMPLETED");
        then(equipmentMaintenance).should().startMaintenance(done.workOrder().getEquipmentId(),
                "Work order " + WorkOrder.formatNumber(done.workOrder().getNumber()) + " started");
    }
}
