package com.workix.recommendation;

import com.workix.analytics.ReliabilityFigures;
import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.DowntimeHistory;
import com.workix.failureanalysis.EquipmentFailures;
import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReported;
import com.workix.failureanalysis.InvestigationCompleted;
import com.workix.failureanalysis.InvestigationDirectory;
import com.workix.failureanalysis.InvestigationDirectory.InvestigationSummary;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.RepeatFailures;
import com.workix.failureanalysis.RepeatFailures.Failure;
import com.workix.failureanalysis.RepeatFailures.RepeatFailure;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.inventory.CriticalSpares;
import com.workix.inventory.CriticalSpares.SpareStock;
import com.workix.inventory.CriticalStockChanged;
import com.workix.inventory.DraftPurchaseRequests;
import com.workix.inventory.DraftPurchaseRequests.PurchaseRequestSummary;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.PurchaseRequestStatusChanged;
import com.workix.maintenance.MaintenanceScheduleChanged;
import com.workix.maintenance.OverdueSchedules;
import com.workix.maintenance.OverdueSchedules.OverdueSchedule;
import com.workix.organization.OrganizationDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.RecommendationThresholds;
import com.workix.recommendation.internal.service.RecommendationService;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.CorrectiveOrders;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderFigures;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderStatusChanged;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

/**
 * Module test of the recommendations (US-13.1, US-13.2): the events that run a rule at once, expire a recommendation
 * or complete it, and the events it publishes. The other modules are mocks of their public interfaces; the whole story
 * is in {@code RecommendationsIT}.
 */
@WorkixModuleTest
class RecommendationModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    UserDirectory users;

    @MockitoBean
    EquipmentCatalog equipment;

    @MockitoBean
    RepeatFailures repeatFailures;

    @MockitoBean
    InvestigationDirectory investigations;

    @MockitoBean
    OverdueSchedules overdueSchedules;

    @MockitoBean
    CriticalSpares spares;

    @MockitoBean
    DraftPurchaseRequests purchaseRequests;

    @MockitoBean
    WorkOrderDirectory workOrders;

    @MockitoBean
    EquipmentFailures failures;

    @MockitoBean
    EquipmentInvestigations equipmentInvestigations;

    @MockitoBean
    DowntimeHistory downtime;

    @MockitoBean
    ReliabilityFigures reliability;

    @MockitoBean
    CorrectiveOrders correctiveOrders;

    @MockitoBean
    WorkOrderFigures workOrderFigures;

    @MockitoBean
    OrganizationSettingsLookup settings;

    /** For the scheduled job, which the tests do not run. */
    @MockitoBean
    OrganizationDirectory organizations;

    @Autowired
    RecommendationService recommendations;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID manager;
    UUID press;
    UUID seal;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        manager = UUID.randomUUID();
        press = UUID.randomUUID();
        seal = UUID.randomUUID();
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ?, 'not-a-hash', 'Mia Manager')""", manager, organization,
                manager + "@example.com");
        given(currentUser.require()).willReturn(new CurrentUser(manager, organization, "mia@example.com",
                EnumSet.allOf(Permission.class)));
        given(users.findUsers(anyCollection())).willReturn(Map.of());
        given(equipment.find(press)).willReturn(Optional.of(
                new EquipmentSummary(press, "PRS-01", "Press", EquipmentStatus.RUNNING, Criticality.HIGH)));
        given(settings.timeZone()).willReturn(ZoneOffset.UTC);
        given(settings.recommendationThresholds()).willReturn(
                new RecommendationThresholds(3, 90, 20, 20, 3, 3, 60, null));
    }

    void hydraulicFailures(int times) {
        given(repeatFailures.of(press)).willReturn(times == 0 ? List.of() : List.of(new RepeatFailure(press,
                FailureCategory.HYDRAULIC, Collections.nCopies(times,
                        new Failure(UUID.randomUUID(), "FR-000001", Instant.parse("2026-11-01T08:00:00Z"))), 3, 30,
                null)));
    }

    void maintenanceOverdue(boolean overdue) {
        given(overdueSchedules.overdueBy(any(), anyInt(), eq(press))).willReturn(!overdue ? List.of()
                : List.of(new OverdueSchedule(UUID.randomUUID(), press, "Grease", LocalDate.of(2026, 10, 1), 9,
                        null)));
    }

    /** What an open recommendation about the subject looks like in the database. */
    UUID insert(String rule, String subjectType, UUID subject, String status) {
        UUID id = UUID.randomUUID();
        boolean decided = !status.equals("PENDING_REVIEW");
        jdbc.update("""
                insert into recommendation (id, created_at, updated_at, organization_id, number, rule, subject_type,
                    subject_id, priority, status, summary, evidence, generated_at, evidence_updated_at, reviewed_at,
                    reviewed_by)
                values (?, now(), now(), ?, 1, ?, ?, ?, 'HIGH', ?, 'Found', \
                    '{"metrics":[],"thresholds":[],"records":[]}'::jsonb, now(), now(), \
                    case when ? then now() end, ?)""",
                id, organization, rule, subjectType, subject, status, decided, decided ? manager : null);
        return id;
    }

    void insertAction(UUID recommendation, String type, UUID target) {
        jdbc.update("""
                insert into recommendation_action (id, created_at, updated_at, organization_id, recommendation_id, type,
                                                   target_id)
                values (gen_random_uuid(), now(), now(), ?, ?, ?, ?)""", organization, recommendation, type, target);
    }

    @Test
    void aBreakdownThatRepeatsAFailureIsRecommendedAtOnce(Scenario scenario) {
        hydraulicFailures(3);

        scenario.publish(new FailureReported(UUID.randomUUID(), organization, UUID.randomUUID(), 3, press, null,
                        FailureCategory.HYDRAULIC, 2, 2, 1, false, Instant.now(), UUID.randomUUID(), manager))
                .andWaitForEventOfType(RecommendationGenerated.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.rule()).isEqualTo(RecommendationRule.REPEAT_FAILURE);
                    assertThat(event.subject()).isEqualTo(RecommendationSubject.EQUIPMENT);
                    assertThat(event.subjectId()).isEqualTo(press);
                    assertThat(event.priority()).isEqualTo(WorkOrderPriority.HIGH);
                    assertThat(event.number()).isEqualTo(1);
                    assertThat(event.summary()).contains("hydraulic");
                });
    }

    @Test
    void aShortCriticalSpareIsRecommendedAtOnce(Scenario scenario) {
        given(spares.find(seal)).willReturn(Optional.of(new SpareStock(seal, "SEAL-63", "Seal kit", "SET", true,
                BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, BigDecimal.TWO, BigDecimal.ONE, true)));

        scenario.publish(new CriticalStockChanged(UUID.randomUUID(), organization, seal, true))
                .andWaitForEventOfType(RecommendationGenerated.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.rule()).isEqualTo(RecommendationRule.CRITICAL_STOCK_LOW);
                    assertThat(event.subjectId()).isEqualTo(seal);
                });
    }

    @Test
    void maintenanceThatWasDoneExpiresItsRecommendation(Scenario scenario) {
        UUID id = insert("PM_OVERDUE", "EQUIPMENT", press, "PENDING_REVIEW");
        maintenanceOverdue(false);

        scenario.publish(new MaintenanceScheduleChanged(UUID.randomUUID(), organization, UUID.randomUUID(), press,
                        "Grease", MaintenanceScheduleChanged.Change.COMPLETED, LocalDate.of(2026, 10, 1),
                        LocalDate.of(2026, 11, 1), UUID.randomUUID(), null))
                .andWaitForEventOfType(RecommendationStatusChanged.class)
                .matching(event -> event.recommendationId().equals(id))
                .toArriveAndVerify(event -> {
                    assertThat(event.previousStatus()).isEqualTo(RecommendationStatus.PENDING_REVIEW);
                    assertThat(event.newStatus()).isEqualTo(RecommendationStatus.EXPIRED);
                    assertThat(event.changedBy()).isNull();
                });
    }

    @Test
    void closingTheWorkOrderCompletesTheRecommendation(Scenario scenario) {
        UUID order = UUID.randomUUID();
        UUID id = insert("PM_OVERDUE", "EQUIPMENT", press, "IN_PROGRESS");
        insertAction(id, "WORK_ORDER", order);
        given(workOrders.findAll(anyCollection())).willReturn(Map.of(order, new WorkOrderSummary(order, 1,
                "WO-000001", WorkOrderStatus.CLOSED, WorkOrderPriority.HIGH, null, press, null, null, null)));

        scenario.publish(new WorkOrderStatusChanged(UUID.randomUUID(), organization, order,
                        WorkOrderStatus.COMPLETED, WorkOrderStatus.CLOSED, manager, null, Instant.now()))
                .andWaitForEventOfType(RecommendationStatusChanged.class)
                .matching(event -> event.recommendationId().equals(id))
                .toArriveAndVerify(event ->
                        assertThat(event.newStatus()).isEqualTo(RecommendationStatus.COMPLETED));
    }

    @Test
    void completingTheInvestigationCompletesTheRecommendation(Scenario scenario) {
        UUID investigation = UUID.randomUUID();
        UUID id = insert("REPEAT_FAILURE", "EQUIPMENT", press, "IN_PROGRESS");
        insertAction(id, "INVESTIGATION", investigation);
        hydraulicFailures(0);
        given(investigations.findAll(anyCollection())).willReturn(Map.of(investigation, new InvestigationSummary(
                investigation, "INV-000001", InvestigationStatus.COMPLETED, press)));

        scenario.publish(new InvestigationCompleted(UUID.randomUUID(), organization, investigation, 1, press,
                        FailureCategory.HYDRAULIC, RootCauseCategory.MACHINE, List.of(), manager))
                .andWaitForEventOfType(RecommendationStatusChanged.class)
                .matching(event -> event.recommendationId().equals(id))
                .toArriveAndVerify(event ->
                        assertThat(event.newStatus()).isEqualTo(RecommendationStatus.COMPLETED));
    }

    /** Nothing will be ordered, so the recommendation is over; the next shortage raises a new one. */
    @Test
    void aRejectedPurchaseRequestExpiresTheRecommendation(Scenario scenario) {
        UUID request = UUID.randomUUID();
        UUID id = insert("CRITICAL_STOCK_LOW", "SPARE_PART", seal, "IN_PROGRESS");
        insertAction(id, "PURCHASE_REQUEST", request);
        given(purchaseRequests.findAll(anyCollection())).willReturn(Map.of(request,
                new PurchaseRequestSummary(request, "PR-000001", "REJECTED", true)));

        scenario.publish(new PurchaseRequestStatusChanged(UUID.randomUUID(), organization, request, 1,
                        PurchaseRequestStatus.SUBMITTED, PurchaseRequestStatus.REJECTED, UUID.randomUUID(), manager,
                        "Too expensive"))
                .andWaitForEventOfType(RecommendationStatusChanged.class)
                .matching(event -> event.recommendationId().equals(id))
                .toArriveAndVerify(event -> assertThat(event.newStatus()).isEqualTo(RecommendationStatus.EXPIRED));
    }

    @Test
    void rejectingAnnouncesWhoAndWhy(Scenario scenario) {
        UUID id = insert("PM_OVERDUE", "EQUIPMENT", press, "PENDING_REVIEW");

        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> recommendations.reject(id, 0, "Being replaced"));
                })
                .andWaitForEventOfType(RecommendationStatusChanged.class)
                .matching(event -> event.recommendationId().equals(id))
                .toArriveAndVerify(event -> {
                    assertThat(event.newStatus()).isEqualTo(RecommendationStatus.REJECTED);
                    assertThat(event.changedBy()).isEqualTo(manager);
                    assertThat(event.reason()).isEqualTo("Being replaced");
                });
    }
}
