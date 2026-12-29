package com.workix.notification;

import com.workix.analytics.ReportExportFinished;
import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReported;
import com.workix.failureanalysis.InvestigationAssigned;
import com.workix.failureanalysis.InvestigationDirectory;
import com.workix.failureanalysis.InvestigationDirectory.InvestigationSummary;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.CriticalSpares;
import com.workix.inventory.CriticalSpares.SpareStock;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.PurchaseRequestStatusChanged;
import com.workix.inventory.StockBelowMinimum;
import com.workix.organization.OrganizationDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.priority.PriorityOverridden;
import com.workix.priority.PriorityUpdated;
import com.workix.recommendation.RecommendationGenerated;
import com.workix.recommendation.RecommendationRule;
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
import java.time.LocalDate;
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
 * Module test of notifications (US-11.1, US-11.2): each event reaches the people FR-11 names, only after its transaction
 * committed and only once per person, and types that were turned off stay quiet except for Critical items. The other
 * modules are mocks of their public interfaces; the API is in {@code NotificationsIT}, sending emails in {@code EmailsIT}.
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
    InvestigationDirectory investigations;

    @MockitoBean
    CriticalSpares spares;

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
    UUID factoryManager;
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
        factoryManager = user();
        press = UUID.randomUUID();
        order = UUID.randomUUID();

        Map<UUID, UserSummary> people = Map.of(
                manager, person(manager, true, MANAGER), secondManager, person(secondManager, true, MANAGER),
                technician, person(technician, true), helper, person(helper, true),
                storekeeper, person(storekeeper, true, Permission.INVENTORY_MANAGE, Permission.RECOMMENDATION_READ),
                leaver, person(leaver, false),
                factoryManager, person(factoryManager, true, Permission.REPORT_VIEW, Permission.FAILURE_READ,
                        Permission.PURCHASE_REQUEST_APPROVE));
        given(users.activeUsersWith(any())).willReturn(List.of());
        given(users.activeUsersWith(Permission.WORK_ORDER_MANAGE))
                .willReturn(List.of(people.get(manager), people.get(secondManager)));
        given(users.activeUsersWith(Permission.MAINTENANCE_PLAN_MANAGE)).willReturn(List.of(people.get(manager)));
        given(users.activeUsersWith(Permission.REPORT_VIEW))
                .willReturn(List.of(people.get(manager), people.get(factoryManager)));
        given(users.activeUsersWith(Permission.PURCHASE_REQUEST_APPROVE))
                .willReturn(List.of(people.get(factoryManager), people.get(secondManager)));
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

    static final Permission[] MANAGER = {Permission.WORK_ORDER_MANAGE, Permission.MAINTENANCE_PLAN_MANAGE,
            Permission.RECOMMENDATION_READ, Permission.RECOMMENDATION_REVIEW, Permission.REPORT_VIEW,
            Permission.FAILURE_READ};

    static UserSummary person(UUID id, boolean active, Permission... permissions) {
        return new UserSummary(id, "Test User", id + "@example.com", active, Set.of(permissions));
    }

    void order(WorkOrderStatus status, WorkOrderPriority priority, UUID lead) {
        order(status, priority, lead, null);
    }

    void order(WorkOrderStatus status, WorkOrderPriority priority, UUID lead, UUID failureReport) {
        given(workOrders.find(order)).willReturn(Optional.of(new WorkOrderSummary(order, 7, "WO-000007", status,
                priority, null, press, lead, LocalDate.of(2026, 11, 9), failureReport)));
    }

    void choose(UUID user, String type, boolean inApp, Boolean email) {
        jdbc.update("""
                insert into notification_preference (id, created_at, updated_at, organization_id, user_id, type,
                                                     in_app_enabled, email_enabled)
                values (gen_random_uuid(), now(), now(), ?, ?, ?, ?, ?)""", organization, user, type, inApp, email);
    }

    void turnOff(UUID user, String type) {
        choose(user, type, false, null);
    }

    List<UUID> emailed(String type) {
        return jdbc.queryForList("select recipient_id from notification_email where organization_id = ? and type = ?",
                UUID.class, organization, type);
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
        assertThat(emailed("BREAKDOWN_REPORTED")).as("also by email (sub-task 11.2.5)")
                .containsExactlyInAnyOrder(manager, secondManager);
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
        for (String table : List.of("notification", "notification_email")) {
            assertThat(jdbc.queryForList("select distinct source_event_id from " + table
                    + " where organization_id = ?", UUID.class, organization)).containsExactly(committed.eventId());
        }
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
        assertThat(emailed("BREAKDOWN_REPORTED")).hasSize(4);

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
        scenario.publish(new PriorityOverridden(UUID.randomUUID(), organization, order, UUID.randomUUID(),
                        WorkOrderPriority.MEDIUM, WorkOrderPriority.CRITICAL, WorkOrderPriority.MEDIUM,
                        new BigDecimal("2.40"), false, "Customer is waiting", manager))
                .andWaitForStateChange(() -> recipients("CRITICAL_WORK_ORDER"), found -> found.size() == 6);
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
            publisher.publishEvent(new PriorityOverridden(UUID.randomUUID(), organization, order, UUID.randomUUID(),
                    WorkOrderPriority.CRITICAL, WorkOrderPriority.LOW, WorkOrderPriority.CRITICAL,
                    new BigDecimal("4.60"), false, "Not urgent", manager));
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
        assertThat(emailed("LOW_STOCK")).as("only critical spares are emailed").isEmpty();

        given(spares.find(part)).willReturn(Optional.of(new SpareStock(part, "BRG-6204", "Ball bearing", "EA", true,
                BigDecimal.TWO, BigDecimal.ZERO, BigDecimal.TWO, BigDecimal.TEN, BigDecimal.TEN, true)));
        scenario.publish(new StockBelowMinimum(UUID.randomUUID(), organization, part, "BRG-6204", "Ball bearing", "EA",
                        new BigDecimal("2.000"), new BigDecimal("10.000")))
                .andWaitForStateChange(() -> emailed("LOW_STOCK"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(storekeeper));
    }

    /** Sub-task 11.2.4: the maintenance managers already have the breakdown and its Critical work order. */
    @Test
    void aCriticalBreakdownReachesTheFactoryManagerOnce(Scenario scenario) {
        UUID report = UUID.randomUUID();
        order(WorkOrderStatus.OPEN, WorkOrderPriority.CRITICAL, null, report);
        scenario.publish(priority(null, WorkOrderPriority.CRITICAL, true))
                .andWaitForStateChange(() -> recipients("CRITICAL_BREAKDOWN"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(factoryManager));
        assertThat(only(factoryManager))
                .containsEntry("title", "Critical breakdown on PRS-01 Main press")
                .containsEntry("message", "WO-000007 has Critical priority. Nobody is assigned yet.")
                .containsEntry("critical", true)
                .containsEntry("target_type", "FAILURE_REPORT")
                .containsEntry("target_id", report);
        assertThat(emailed("CRITICAL_BREAKDOWN")).containsExactly(factoryManager);

        // Lowered and raised again: the managers hear about the order, the factory manager knows the breakdown.
        scenario.publish(priority(WorkOrderPriority.HIGH, WorkOrderPriority.CRITICAL, true))
                .andWaitForStateChange(() -> recipients("CRITICAL_WORK_ORDER"), found -> found.size() == 4);
        assertThat(recipients("CRITICAL_BREAKDOWN")).hasSize(1);
    }

    @Test
    void aPreventiveOrderFromAScheduleReachesTheMaintenanceManagers(Scenario scenario) {
        order(WorkOrderStatus.OPEN, WorkOrderPriority.MEDIUM, null);
        scenario.publish(new WorkOrderCreated(UUID.randomUUID(), organization, order, 7, press,
                        WorkOrderType.PREVENTIVE, WorkOrderSource.SCHEDULE, WorkOrderPriority.MEDIUM, null,
                        UUID.randomUUID(), null))
                .andWaitForStateChange(() -> recipients("PREVENTIVE_ORDER_CREATED"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(manager));
        assertThat(only(manager))
                .containsEntry("title", "Preventive maintenance planned for PRS-01 Main press")
                .containsEntry("message",
                        "WO-000007 was created by its schedule and is due on 9 Nov 2026. Nobody is assigned yet.");
        assertThat(emailed("PREVENTIVE_ORDER_CREATED")).containsExactly(manager);
    }

    @Test
    void anInvestigationReachesItsInvestigator(Scenario scenario) {
        UUID investigation = UUID.randomUUID();
        given(investigations.findAll(List.of(investigation))).willReturn(Map.of(investigation,
                new InvestigationSummary(investigation, "INV-000004", InvestigationStatus.OPEN, press)));
        scenario.publish(new InvestigationAssigned(UUID.randomUUID(), organization, investigation, 4, technician,
                        LocalDate.of(2026, 11, 16), manager))
                .andWaitForStateChange(() -> recipients("INVESTIGATION_ASSIGNED"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(technician));
        assertThat(only(technician))
                .containsEntry("title", "INV-000004 was assigned to you")
                .containsEntry("message", "Find out why PRS-01 Main press failed, by 16 Nov 2026.")
                .containsEntry("target_type", "INVESTIGATION")
                .containsEntry("target_id", investigation);
        assertThat(emailed("INVESTIGATION_ASSIGNED")).containsExactly(technician);
    }

    /** FR-11: the maintenance managers, about spare parts the inventory managers; in the app unless they ask for email. */
    @Test
    void aRecommendationReachesWhoeverDecidesAboutIt(Scenario scenario) {
        choose(secondManager, "RECOMMENDATION_CREATED", true, true);
        scenario.publish(recommendation(RecommendationRule.PM_OVERDUE, press))
                .andWaitForStateChange(() -> recipients("RECOMMENDATION_CREATED"), found -> found.size() == 2)
                .andVerify(found -> assertThat(found).containsExactlyInAnyOrder(manager, secondManager));
        assertThat(emailed("RECOMMENDATION_CREATED")).containsExactly(secondManager);
        assertThat(only(manager)).containsEntry("title", "New recommendation, High priority")
                .containsEntry("message", "What the rule found.").containsEntry("target_type", "RECOMMENDATION");

        scenario.publish(recommendation(RecommendationRule.CRITICAL_STOCK_LOW, UUID.randomUUID()))
                .andWaitForStateChange(() -> recipients("RECOMMENDATION_CREATED"), found -> found.size() == 3)
                .andVerify(found -> assertThat(found).contains(storekeeper));
    }

    RecommendationGenerated recommendation(RecommendationRule rule, UUID subject) {
        return new RecommendationGenerated(UUID.randomUUID(), organization, UUID.randomUUID(), 9, rule, rule.subject(),
                subject, WorkOrderPriority.HIGH, "What the rule found.");
    }

    /** Sub-task 11.2.4: the approvers when it is submitted, but not whoever asked; the requester when it is decided. */
    @Test
    void aPurchaseRequestReachesTheApproversAndThenItsRequester(Scenario scenario) {
        UUID request = UUID.randomUUID();
        scenario.publish(purchase(request, PurchaseRequestStatus.DRAFT, PurchaseRequestStatus.SUBMITTED, secondManager,
                        null))
                .andWaitForStateChange(() -> recipients("PURCHASE_REQUEST_SUBMITTED"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(factoryManager));
        assertThat(only(factoryManager)).containsEntry("title", "PR-000012 is waiting for your approval")
                .containsEntry("message", "Requested by Test User.")
                .containsEntry("target_type", "PURCHASE_REQUEST").containsEntry("target_id", request);

        scenario.publish(purchase(request, PurchaseRequestStatus.SUBMITTED, PurchaseRequestStatus.REJECTED,
                        factoryManager, "Too expensive,\nask for another quote."))
                .andWaitForStateChange(() -> recipients("PURCHASE_REQUEST_DECIDED"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(secondManager));
        assertThat(only(secondManager)).containsEntry("title", "PR-000012 was rejected")
                .containsEntry("message", "Rejected by Test User. Too expensive, ask for another quote.");
        assertThat(emailed("PURCHASE_REQUEST_SUBMITTED")).containsExactly(factoryManager);
        assertThat(emailed("PURCHASE_REQUEST_DECIDED")).containsExactly(secondManager);

        // The other steps concern nobody who has to act.
        tx.executeWithoutResult(status -> publisher.publishEvent(purchase(request, PurchaseRequestStatus.APPROVED,
                PurchaseRequestStatus.ORDERED, storekeeper, null)));
        scenario.publish(purchase(request, PurchaseRequestStatus.SUBMITTED, PurchaseRequestStatus.APPROVED,
                        factoryManager, "n".repeat(1000)))
                .andWaitForStateChange(() -> recipients("PURCHASE_REQUEST_DECIDED"), found -> found.size() == 2);
        assertThat(recipients("PURCHASE_REQUEST_SUBMITTED")).hasSize(1);
    }

    PurchaseRequestStatusChanged purchase(UUID request, PurchaseRequestStatus previous, PurchaseRequestStatus current,
            UUID changedBy, String reason) {
        return new PurchaseRequestStatusChanged(UUID.randomUUID(), organization, request, 12, previous, current,
                secondManager, changedBy, reason);
    }

    /** Sub-task 11.2.3: the app and email are chosen separately. */
    @Test
    void emailHasItsOwnPreference(Scenario scenario) {
        choose(manager, "BREAKDOWN_REPORTED", true, false);
        choose(secondManager, "BREAKDOWN_REPORTED", false, true);
        scenario.publish(breakdown())
                .andWaitForStateChange(() -> emailed("BREAKDOWN_REPORTED"), found -> !found.isEmpty())
                .andVerify(found -> assertThat(found).containsExactly(secondManager));
        assertThat(recipients("BREAKDOWN_REPORTED")).containsExactly(manager);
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
