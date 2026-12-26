package com.workix.notification;

import com.workix.analytics.ReportExportFinished;
import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReported;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.StockBelowMinimum;
import com.workix.organization.OrganizationDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.priority.PriorityUpdated;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.OverdueMaintenance;
import com.workix.workorder.WorkOrderAssigned;
import com.workix.workorder.WorkOrderCreated;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderPriorityChanged;
import com.workix.workorder.WorkOrderSource;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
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

/**
 * Module test of notifications (US-11.1): each event reaches the people FR-11 names, only after its transaction
 * committed and only once per person, and types that were turned off stay quiet except for Critical items. The other
 * modules are mocks of their public interfaces; the API is in {@code NotificationsIT}.
 */
@WorkixModuleTest
class NotificationModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    UserDirectory users;

    @MockitoBean
    EquipmentCatalog equipment;

    @MockitoBean
    WorkOrderDirectory workOrders;

    @MockitoBean
    OverdueMaintenance overdueMaintenance;

    @MockitoBean
    OrganizationSettingsLookup settings;

    @MockitoBean
    OrganizationDirectory organizations;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ApplicationEventPublisher publisher;

    @Autowired
    TransactionTemplate tx;

    UUID organization;
    UUID manager;
    UUID secondManager;
    UUID technician;
    UUID helper;
    UUID storekeeper;
    UUID leaver;
    UUID press;
    UUID order;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        manager = user();
        secondManager = user();
        technician = user();
        helper = user();
        storekeeper = user();
        leaver = user();
        press = UUID.randomUUID();
        order = UUID.randomUUID();

        Map<UUID, UserSummary> people = Map.of(
                manager, person(manager, true), secondManager, person(secondManager, true),
                technician, person(technician, true), helper, person(helper, true),
                storekeeper, person(storekeeper, true), leaver, person(leaver, false));
        given(users.activeUsersWith(any())).willReturn(List.of());
        given(users.activeUsersWith(Permission.WORK_ORDER_MANAGE))
                .willReturn(List.of(people.get(manager), people.get(secondManager)));
        given(users.activeUsersWith(Permission.INVENTORY_MANAGE)).willReturn(List.of(people.get(storekeeper)));
        given(users.findUsers(anyCollection())).willAnswer(invocation -> {
            Collection<UUID> ids = invocation.getArgument(0);
            return ids.stream().filter(people::containsKey)
                    .collect(Collectors.toMap(Function.identity(), people::get));
        });
        given(equipment.find(press)).willReturn(Optional.of(new EquipmentSummary(press, "PRS-01", "Main press",
                EquipmentStatus.STOPPED, Criticality.HIGH)));
        order(WorkOrderStatus.OPEN, WorkOrderPriority.HIGH, null);
    }

    UUID user() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ?, 'not-a-hash', 'Test User')""", id, organization, id + "@example.com");
        return id;
    }

    static UserSummary person(UUID id, boolean active) {
        return new UserSummary(id, "Test User", id + "@example.com", active, Set.of());
    }

    void order(WorkOrderStatus status, WorkOrderPriority priority, UUID lead) {
        given(workOrders.find(order)).willReturn(Optional.of(
                new WorkOrderSummary(order, 7, "WO-000007", status, priority, null, press, lead)));
    }

    void turnOff(UUID user, String type) {
        jdbc.update("""
                insert into notification_preference (id, created_at, updated_at, organization_id, user_id, type,
                                                     in_app_enabled)
                values (gen_random_uuid(), now(), now(), ?, ?, ?, false)""", organization, user, type);
    }

    List<UUID> recipients(String type) {
        return jdbc.queryForList("select recipient_id from notification where organization_id = ? and type = ?",
                UUID.class, organization, type);
    }

    Map<String, Object> only(UUID recipient) {
        return jdbc.queryForMap("select * from notification where organization_id = ? and recipient_id = ?",
                organization, recipient);
    }

    FailureReported breakdown() {
        return new FailureReported(UUID.randomUUID(), organization, UUID.randomUUID(), 3, press, null,
                FailureCategory.HYDRAULIC, 3, 4, 2, true, Instant.now(), order, technician);
    }

    PriorityUpdated priority(WorkOrderPriority previous, WorkOrderPriority priority, boolean applied) {
        return new PriorityUpdated(UUID.randomUUID(), organization, order, UUID.randomUUID(), previous, priority,
                new BigDecimal("4.60"), "PRI-1.0", applied);
    }

    WorkOrderAssigned assigned(WorkOrderPriority priority, UUID lead, Set<UUID> helpers, Set<UUID> newlyAssigned) {
        return new WorkOrderAssigned(UUID.randomUUID(), organization, order, 7, priority, lead, null, helpers,
                newlyAssigned, false, manager);
    }

    @Test
    void aBreakdownReachesTheMaintenanceManagers(Scenario scenario) {
        FailureReported event = breakdown();
        scenario.publish(event)
                .andWaitForStateChange(() -> recipients("BREAKDOWN_REPORTED"), found -> found.size() == 2)
                .andVerify(found -> assertThat(found).containsExactlyInAnyOrder(manager, secondManager));

        assertThat(only(manager))
                .containsEntry("title", "Breakdown on PRS-01 Main press")
                .containsEntry("message", "The equipment has stopped. WO-000007 was created with High priority.")
                .containsEntry("critical", false)
                .containsEntry("target_type", "WORK_ORDER")
                .containsEntry("target_id", order)
                .containsEntry("source_event_id", event.eventId())
                .containsEntry("read_at", null);
    }

    /** Acceptance criterion: created after the transaction commits, nothing on rollback. */
    @Test
    void nothingIsSentWhenTheBusinessTransactionRollsBack(Scenario scenario) {
        FailureReported rolledBack = breakdown();
        tx.executeWithoutResult(status -> {
            publisher.publishEvent(rolledBack);
            status.setRollbackOnly();
        });

        // A committed event published later has arrived, so the rolled back one had its chance.
        FailureReported committed = breakdown();
        scenario.publish(committed)
                .andWaitForStateChange(() -> recipients("BREAKDOWN_REPORTED"), found -> found.size() >= 2);
        assertThat(jdbc.queryForList("select distinct source_event_id from notification where organization_id = ?",
                UUID.class, organization)).containsExactly(committed.eventId());
    }

    @Test
    void anEventDeliveredTwiceNotifiesOnce(Scenario scenario) {
        FailureReported event = breakdown();
        scenario.publish(event)
                .andWaitForStateChange(() -> recipients("BREAKDOWN_REPORTED"), found -> found.size() == 2);
        tx.executeWithoutResult(status -> publisher.publishEvent(event));
        scenario.publish(breakdown())
                .andWaitForStateChange(() -> recipients("BREAKDOWN_REPORTED"), found -> found.size() >= 4)
                .andVerify(found -> assertThat(found).hasSize(4));

        // Two deliveries at the same moment both see "not sent yet"; the constraint stops the second.
        assertThatThrownBy(() -> jdbc.update("""
                insert into notification (id, created_at, updated_at, organization_id, recipient_id, type, critical,
                                          title, message, target_type, target_id, source_event_id)
                select gen_random_uuid(), now(), now(), organization_id, recipient_id, type, critical, title, message,
                       target_type, target_id, source_event_id
                from notification where organization_id = ? and source_event_id = ?""", organization, event.eventId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_notification_source");
    }

    @Test
    void anAssignmentReachesOnlyTheNewTechnicians(Scenario scenario) {
        order(WorkOrderStatus.ASSIGNED, WorkOrderPriority.HIGH, technician);
        scenario.publish(assigned(WorkOrderPriority.HIGH, technician, Set.of(helper, leaver, storekeeper),
                        Set.of(technician, helper, leaver)))
                .andWaitForStateChange(() -> recipients("WORK_ORDER_ASSIGNED"), found -> found.size() == 2)
                .andVerify(found -> assertThat(found).containsExactlyInAnyOrder(technician, helper));

        assertThat(only(technician))
                .containsEntry("title", "WO-000007 was assigned to you")
                .containsEntry("message", "PRS-01 Main press, High priority. You are the lead technician.");
        assertThat(only(helper)).containsEntry("message", "PRS-01 Main press, High priority. You are a helper.");
    }

    @Test
    void aWorkOrderThatBecomesCriticalReachesTheManagersAndItsLead(Scenario scenario) {
        order(WorkOrderStatus.ASSIGNED, WorkOrderPriority.CRITICAL, technician);
        scenario.publish(priority(WorkOrderPriority.HIGH, WorkOrderPriority.CRITICAL, true))
                .andWaitForStateChange(() -> recipients("CRITICAL_WORK_ORDER"), found -> found.size() == 3)
                .andVerify(found -> assertThat(found).containsExactlyInAnyOrder(manager, secondManager, technician));
        assertThat(only(technician)).containsEntry("title", "WO-000007 has Critical priority")
                .containsEntry("critical", true);
    }

    @Test
    void aWorkOrderSetToCriticalByHandIsAnnouncedToo(Scenario scenario) {
        order(WorkOrderStatus.OPEN, WorkOrderPriority.CRITICAL, null);
        scenario.publish(new WorkOrderCreated(UUID.randomUUID(), organization, order, 7, press,
                        WorkOrderType.CORRECTIVE, WorkOrderSource.MANUAL, WorkOrderPriority.CRITICAL, null, null,
                        manager))
                .andWaitForStateChange(() -> recipients("CRITICAL_WORK_ORDER"), found -> found.size() == 2);
        scenario.publish(new WorkOrderPriorityChanged(UUID.randomUUID(), organization, order,
                        WorkOrderPriority.MEDIUM, WorkOrderPriority.CRITICAL, manager))
                .andWaitForStateChange(() -> recipients("CRITICAL_WORK_ORDER"), found -> found.size() == 4);
    }

    @Test
    void ordersThatAreNotNewlyCriticalAlarmNobody(Scenario scenario) {
        // Critical before, not applied (finished), a breakdown order the engine announces itself, not Critical.
        order(WorkOrderStatus.OPEN, WorkOrderPriority.CRITICAL, null);
        tx.executeWithoutResult(status -> {
            publisher.publishEvent(priority(WorkOrderPriority.CRITICAL, WorkOrderPriority.CRITICAL, true));
            publisher.publishEvent(priority(null, WorkOrderPriority.CRITICAL, false));
            publisher.publishEvent(priority(null, WorkOrderPriority.HIGH, true));
            publisher.publishEvent(new WorkOrderCreated(UUID.randomUUID(), organization, order, 7, press,
                    WorkOrderType.CORRECTIVE, WorkOrderSource.BREAKDOWN, WorkOrderPriority.CRITICAL,
                    UUID.randomUUID(), null, null));
            publisher.publishEvent(new WorkOrderPriorityChanged(UUID.randomUUID(), organization, order,
                    WorkOrderPriority.CRITICAL, WorkOrderPriority.LOW, manager));
        });
        scenario.publish(breakdown())
                .andWaitForStateChange(() -> recipients("BREAKDOWN_REPORTED"), found -> found.size() == 2);
        assertThat(recipients("CRITICAL_WORK_ORDER")).isEmpty();

        // The calculation says Critical, but the order itself is not (any more).
        order(WorkOrderStatus.OPEN, WorkOrderPriority.MEDIUM, null);
        tx.executeWithoutResult(
                status -> publisher.publishEvent(priority(null, WorkOrderPriority.CRITICAL, true)));
        scenario.publish(breakdown())
                .andWaitForStateChange(() -> recipients("BREAKDOWN_REPORTED"), found -> found.size() == 4);
        assertThat(recipients("CRITICAL_WORK_ORDER")).isEmpty();
    }

    @Test
    void lowStockReachesTheInventoryManagers(Scenario scenario) {
        UUID part = UUID.randomUUID();
        scenario.publish(new StockBelowMinimum(UUID.randomUUID(), organization, part, "BRG-6204", "Ball bearing", "EA",
                        new BigDecimal("2.500"), new BigDecimal("10.000")))
                .andWaitForStateChange(() -> recipients("LOW_STOCK"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(storekeeper));
        assertThat(only(storekeeper))
                .containsEntry("title", "Low stock: BRG-6204 Ball bearing")
                .containsEntry("message", "2.5 EA available, the minimum is 10 EA.")
                .containsEntry("target_type", "SPARE_PART")
                .containsEntry("target_id", part);
    }

    /** Exports are personal, so are the notifications about them (US-12.4). */
    @Test
    void aFinishedExportReachesWhoeverAskedForIt(Scenario scenario) {
        UUID export = UUID.randomUUID();
        scenario.publish(new ReportExportFinished(UUID.randomUUID(), organization, export, "Downtime",
                        "1 Oct 2026 to 31 Oct 2026", manager, true))
                .andWaitForStateChange(() -> recipients("REPORT_EXPORT"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(manager));
        assertThat(only(manager))
                .containsEntry("title", "Downtime report is ready")
                .containsEntry("message", "1 Oct 2026 to 31 Oct 2026. Download the file from the reports page.")
                .containsEntry("target_type", "REPORT_EXPORT")
                .containsEntry("target_id", export);

        scenario.publish(new ReportExportFinished(UUID.randomUUID(), organization, UUID.randomUUID(), "CAPA status",
                        "all due dates", secondManager, false))
                .andWaitForStateChange(() -> recipients("REPORT_EXPORT"), found -> found.size() == 2);
        assertThat(only(secondManager)).containsEntry("title", "CAPA status report could not be made");
    }

    /** Sub-task 11.1.3: a type can be turned off, except for Critical items. */
    @Test
    void criticalNotificationsIgnoreThePreference(Scenario scenario) {
        turnOff(manager, "BREAKDOWN_REPORTED");
        scenario.publish(breakdown())
                .andWaitForStateChange(() -> recipients("BREAKDOWN_REPORTED"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(secondManager));

        order(WorkOrderStatus.OPEN, WorkOrderPriority.CRITICAL, null);
        scenario.publish(breakdown())
                .andWaitForStateChange(() -> recipients("BREAKDOWN_REPORTED"), found -> found.size() >= 3)
                .andVerify(found -> assertThat(found).containsExactlyInAnyOrder(secondManager, secondManager, manager));
        assertThat(only(manager)).containsEntry("critical", true);

        turnOff(technician, "WORK_ORDER_ASSIGNED");
        scenario.publish(assigned(WorkOrderPriority.CRITICAL, technician, Set.of(), Set.of(technician)))
                .andWaitForStateChange(() -> recipients("WORK_ORDER_ASSIGNED"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(technician));
    }
}
