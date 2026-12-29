package com.workix.audit;

import com.workix.analytics.ReportExportFinished;
import com.workix.analytics.ReportExportRequested;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.equipment.MeterReadingRecorded;
import com.workix.failureanalysis.CauseStatus;
import com.workix.failureanalysis.EffectivenessOutcome;
import com.workix.failureanalysis.InvestigationCauseReviewed;
import com.workix.failureanalysis.InvestigationEffectivenessChecked;
import com.workix.failureanalysis.InvestigationReopened;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.LoginFailed;
import com.workix.identity.Permission;
import com.workix.identity.PermissionDenied;
import com.workix.identity.RefreshTokenReuseDetected;
import com.workix.identity.RoleChanged;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserLoggedIn;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.PurchaseRequestStatusChanged;
import com.workix.inventory.SupplierChanged;
import com.workix.maintenance.MaintenanceScheduleChanged;
import com.workix.organization.EmployeeDepartmentChanged;
import com.workix.organization.MaintenanceTeamChanged;
import com.workix.organization.OrganizationSettingsChanged;
import com.workix.organization.TeamMembershipChanged;
import com.workix.priority.PriorityOverridden;
import com.workix.priority.PriorityUpdated;
import com.workix.recommendation.RecommendationGenerated;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.RecommendationStatusChanged;
import com.workix.recommendation.RecommendationSubject;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.WorkOrderPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * Module test of the audit trail (US-14.1, sub-tasks 14.1.2 to 14.1.4): every audited event becomes one entry with
 * who, what, before and after; an event delivered twice is recorded once; and the database refuses to change or
 * remove entries, for every database user the application has.
 */
@WorkixModuleTest
class AuditModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    UserDirectory users;

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    UUID organization;
    UUID user;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        user = UUID.randomUUID();
        given(currentUser.current()).willReturn(Optional.empty());
    }

    /** Publishes in the organization's scope and transaction, like a service does. */
    void publish(Object event) {
        TenantContext.runAs(organization, () -> tx.executeWithoutResult(status -> events.publishEvent(event)));
    }

    List<Map<String, Object>> entries() {
        return jdbc.queryForList("""
                select actor_id, entity_type, entity_id, action, changes::text as changes, details::text as details,
                       ip_address, request_id
                from audit_log where organization_id = ? order by created_at, id""", organization);
    }

    @Test
    void recordsAStatusChangeWithWhoBeforeAndAfter() {
        UUID press = UUID.randomUUID();
        // A change made outside any web request (a scheduled job, say) has no IP address. Spring's test support
        // binds a fake request from 127.0.0.1 to every test, so this test removes it.
        RequestContextHolder.resetRequestAttributes();
        publish(new EquipmentStatusChanged(UUID.randomUUID(), organization, press, "PRS-01", EquipmentStatus.RUNNING,
                EquipmentStatus.STOPPED, user, "Hydraulic leak"));

        assertThat(entries()).singleElement().satisfies(entry -> {
            assertThat(entry.get("actor_id")).isEqualTo(user);
            assertThat(entry.get("entity_type")).isEqualTo("EQUIPMENT");
            assertThat(entry.get("entity_id")).isEqualTo(press);
            assertThat(entry.get("action")).isEqualTo("STATUS_CHANGED");
            assertThat(entry.get("changes"))
                    .isEqualTo("{\"status\": {\"after\": \"STOPPED\", \"before\": \"RUNNING\"}}");
            assertThat((String) entry.get("details")).contains("\"reason\": \"Hydraulic leak\"")
                    .contains("\"assetCode\": \"PRS-01\"");
            assertThat(entry.get("ip_address")).isNull();
        });
    }

    @Test
    void recordsAMeterReadingWithThePreviousOne() {
        UUID press = UUID.randomUUID();
        publish(new MeterReadingRecorded(UUID.randomUUID(), organization, press, "PRS-01", UUID.randomUUID(),
                Instant.parse("2026-11-02T08:00:00Z"), new BigDecimal("1000.0"), new BigDecimal("3.0"), true, user));

        assertThat(entries()).singleElement().satisfies(entry -> {
            assertThat(entry.get("actor_id")).isEqualTo(user);
            assertThat(entry.get("entity_id")).isEqualTo(press);
            assertThat(entry.get("action")).isEqualTo("METER_READING_RECORDED");
            assertThat((String) entry.get("changes")).contains("1000.0").contains("3.0");
            assertThat((String) entry.get("details")).contains("\"meterReplaced\": true");
        });
    }

    @Test
    void recordsLoginsFailedLoginsTokenReuseAndDenials() {
        UUID session = UUID.randomUUID();
        publish(new UserLoggedIn(UUID.randomUUID(), organization, user));
        publish(new LoginFailed(UUID.randomUUID(), organization, user, LoginFailed.Reason.WRONG_PASSWORD));
        publish(new RefreshTokenReuseDetected(UUID.randomUUID(), organization, user, session));
        publish(new PermissionDenied(UUID.randomUUID(), organization, user, "POST", "/api/v1/roles"));

        assertThat(entries())
                .extracting(entry -> entry.get("action") + " " + entry.get("actor_id") + " " + entry.get("details"))
                .containsExactly(
                        "LOGIN_SUCCEEDED " + user + " {}",
                        "LOGIN_FAILED null {\"reason\": \"WRONG_PASSWORD\"}",
                        "REFRESH_TOKEN_REUSED null {\"outcome\": \"SESSION_REVOKED\", \"sessionId\": \"" + session
                                + "\"}",
                        "PERMISSION_DENIED " + user + " {\"path\": \"/api/v1/roles\", \"method\": \"POST\"}");
    }

    @Test
    void recordsRoleSettingAndPriorityChanges() {
        UUID role = UUID.randomUUID();
        UUID workOrder = UUID.randomUUID();
        publish(new RoleChanged(UUID.randomUUID(), organization, role, "PLANNER", RoleChanged.Change.UPDATED, user,
                EnumSet.of(Permission.WORK_ORDER_READ), EnumSet.of(Permission.WORK_ORDER_READ,
                        Permission.WORK_ORDER_MANAGE)));
        publish(new OrganizationSettingsChanged(UUID.randomUUID(), organization, user,
                Map.of("currency", "LKR", "timeZone", "Asia/Colombo"),
                Map.of("currency", "USD", "timeZone", "Asia/Colombo")));
        publish(new PriorityUpdated(UUID.randomUUID(), organization, workOrder, UUID.randomUUID(),
                WorkOrderPriority.MEDIUM, WorkOrderPriority.CRITICAL, new BigDecimal("4.55"), "PRI-1.0", true));

        assertThat(entries()).extracting(entry -> entry.get("action") + " " + entry.get("changes")).containsExactly(
                "ROLE_UPDATED {\"permissions\": {\"after\": [\"WORK_ORDER_MANAGE\", \"WORK_ORDER_READ\"], "
                        + "\"before\": [\"WORK_ORDER_READ\"]}}",
                "SETTINGS_CHANGED {\"currency\": {\"after\": \"USD\", \"before\": \"LKR\"}}",
                "PRIORITY_CALCULATED {\"priority\": {\"after\": \"CRITICAL\", \"before\": \"MEDIUM\"}}");
    }

    @Test
    void recordsTeamAndDepartmentChanges() {
        UUID team = UUID.randomUUID();
        UUID employee = UUID.randomUUID();
        publish(new MaintenanceTeamChanged(UUID.randomUUID(), organization, team,
                MaintenanceTeamChanged.Change.CREATED, null, "Press team", user));
        publish(new TeamMembershipChanged(UUID.randomUUID(), organization, team, "Press team", employee, true, user));
        publish(new TeamMembershipChanged(UUID.randomUUID(), organization, team, "Press team", employee, false,
                user));
        publish(new EmployeeDepartmentChanged(UUID.randomUUID(), organization, employee, "Press shop",
                UUID.randomUUID(), "Paint shop", user));

        assertThat(entries())
                .extracting(entry -> entry.get("entity_type") + " " + entry.get("action") + " " + entry.get("changes"))
                .containsExactly(
                        "MAINTENANCE_TEAM TEAM_CREATED {\"name\": {\"after\": \"Press team\", \"before\": null}}",
                        "MAINTENANCE_TEAM TEAM_MEMBER_ADDED {}",
                        "MAINTENANCE_TEAM TEAM_MEMBER_REMOVED {}",
                        "USER DEPARTMENT_CHANGED {\"department\": {\"after\": \"Paint shop\", \"before\": \"Press shop\"}}");
    }

    @Test
    void recordsScheduleChangesWithTheNextDueDate() {
        UUID schedule = UUID.randomUUID();
        publish(new MaintenanceScheduleChanged(UUID.randomUUID(), organization, schedule, UUID.randomUUID(),
                "Lubricate bearings", MaintenanceScheduleChanged.Change.CREATED, null, LocalDate.of(2026, 11, 20),
                null, user));
        publish(new MaintenanceScheduleChanged(UUID.randomUUID(), organization, schedule, UUID.randomUUID(),
                "Lubricate bearings", MaintenanceScheduleChanged.Change.COMPLETED, LocalDate.of(2026, 11, 20),
                LocalDate.of(2026, 12, 20), UUID.randomUUID(), null));

        assertThat(entries())
                .extracting(entry -> entry.get("entity_type") + " " + entry.get("action") + " " + entry.get("actor_id")
                        + " " + entry.get("changes"))
                .containsExactly(
                        "MAINTENANCE_SCHEDULE SCHEDULE_CREATED " + user
                                + " {\"nextDueDate\": {\"after\": \"2026-11-20\", \"before\": null}}",
                        "MAINTENANCE_SCHEDULE SCHEDULE_COMPLETED null {\"nextDueDate\": {\"after\": "
                                + "\"2026-12-20\", \"before\": \"2026-11-20\"}}");
    }

    @Test
    void recordsTheReviewOfAFishboneCause() {
        UUID investigation = UUID.randomUUID();
        publish(new InvestigationCauseReviewed(UUID.randomUUID(), organization, investigation, 7, UUID.randomUUID(),
                RootCauseCategory.MACHINE, CauseStatus.POSSIBLE, CauseStatus.RULED_OUT, user));

        assertThat(entries()).singleElement().satisfies(entry -> {
            assertThat(entry.get("entity_type")).isEqualTo("INVESTIGATION");
            assertThat(entry.get("entity_id")).isEqualTo(investigation);
            assertThat(entry.get("action")).isEqualTo("CAUSE_REVIEWED");
            assertThat(entry.get("actor_id")).isEqualTo(user);
            assertThat(entry.get("changes"))
                    .isEqualTo("{\"causeStatus\": {\"after\": \"RULED_OUT\", \"before\": \"POSSIBLE\"}}");
            assertThat((String) entry.get("details")).contains("\"heading\": \"MACHINE\"");
        });
    }

    @Test
    void recordsPriorityOverridesWithTheirReason() {
        UUID workOrder = UUID.randomUUID();
        publish(new PriorityOverridden(UUID.randomUUID(), organization, workOrder, UUID.randomUUID(),
                WorkOrderPriority.MEDIUM, WorkOrderPriority.HIGH, WorkOrderPriority.MEDIUM, new BigDecimal("3.10"),
                false, "Customer audit next week", user));
        publish(new PriorityOverridden(UUID.randomUUID(), organization, workOrder, UUID.randomUUID(),
                WorkOrderPriority.HIGH, WorkOrderPriority.MEDIUM, WorkOrderPriority.MEDIUM, new BigDecimal("3.10"),
                true, null, user));

        assertThat(entries())
                .extracting(entry -> entry.get("action") + " " + entry.get("actor_id") + " " + entry.get("changes")
                        + " " + entry.get("details").toString().contains("Customer audit next week"))
                .containsExactly(
                        "PRIORITY_OVERRIDDEN " + user + " {\"priority\": {\"after\": \"HIGH\", \"before\": "
                                + "\"MEDIUM\"}} true",
                        "PRIORITY_OVERRIDE_REMOVED " + user + " {\"priority\": {\"after\": \"MEDIUM\", "
                                + "\"before\": \"HIGH\"}} false");
    }

    @Test
    void recordsWhyAnInvestigationWasReopened() {
        UUID investigation = UUID.randomUUID();
        UUID failure = UUID.randomUUID();
        publish(new InvestigationReopened(UUID.randomUUID(), organization, investigation, 7,
                "Similar failure after completion: FR-000012.", null, null));
        publish(new InvestigationEffectivenessChecked(UUID.randomUUID(), organization, investigation, 7,
                EffectivenessOutcome.RECURRED, failure));

        assertThat(entries()).allSatisfy(entry -> {
            assertThat(entry.get("entity_type")).isEqualTo("INVESTIGATION");
            assertThat(entry.get("entity_id")).isEqualTo(investigation);
            assertThat(entry.get("actor_id")).isNull();
        });
        assertThat(entries()).extracting(entry -> entry.get("action") + " " + entry.get("changes")).containsExactly(
                "INVESTIGATION_REOPENED {\"status\": {\"after\": \"IN_PROGRESS\", \"before\": \"COMPLETED\"}}",
                "EFFECTIVENESS_CHECKED {}");
        assertThat((String) entries().getFirst().get("details")).contains("FR-000012");
        assertThat((String) entries().getLast().get("details")).contains(failure.toString(), "RECURRED");
    }

    @Test
    void recordsWhoExportedWhat() {
        UUID export = UUID.randomUUID();
        publish(new ReportExportRequested(UUID.randomUUID(), organization, export, "Downtime", "CSV", user));
        publish(new ReportExportFinished(UUID.randomUUID(), organization, export, "Downtime",
                "1 Oct 2026 to 31 Oct 2026", user, true));
        publish(new ReportExportFinished(UUID.randomUUID(), organization, export, "Downtime",
                "1 Oct 2026 to 31 Oct 2026", user, false));

        assertThat(entries())
                .extracting(entry -> entry.get("entity_type") + " " + entry.get("action") + " "
                        + entry.get("actor_id"))
                .containsExactly("REPORT_EXPORT REPORT_REQUESTED " + user, "REPORT_EXPORT REPORT_READY null",
                        "REPORT_EXPORT REPORT_FAILED null");
        assertThat((String) entries().getFirst().get("details"))
                .contains("\"report\": \"Downtime\"", "\"format\": \"CSV\"");
    }

    @Test
    void recordsARecommendationAndWhatWasDecided() {
        UUID recommendation = UUID.randomUUID();
        UUID press = UUID.randomUUID();
        publish(new RecommendationGenerated(UUID.randomUUID(), organization, recommendation, 7,
                RecommendationRule.PM_OVERDUE, RecommendationSubject.EQUIPMENT, press, WorkOrderPriority.HIGH,
                "Lubricate bearings is 4 days overdue."));
        publish(new RecommendationStatusChanged(UUID.randomUUID(), organization, recommendation, 7,
                RecommendationRule.PM_OVERDUE, RecommendationStatus.PENDING_REVIEW, RecommendationStatus.REJECTED,
                user, "Machine is replaced"));

        assertThat(entries())
                .extracting(entry -> entry.get("entity_type") + " " + entry.get("action") + " "
                        + entry.get("actor_id") + " " + entry.get("changes"))
                .containsExactly("RECOMMENDATION RECOMMENDATION_GENERATED null {}",
                        "RECOMMENDATION STATUS_CHANGED " + user
                                + " {\"status\": {\"after\": \"REJECTED\", \"before\": \"PENDING_REVIEW\"}}");
        assertThat((String) entries().getFirst().get("details")).contains(press.toString(), "\"rule\": \"PM_OVERDUE\"");
        assertThat((String) entries().getLast().get("details")).contains("Machine is replaced");
    }

    @Test
    void recordsSuppliersAndEveryStepOfAPurchaseRequest() {
        UUID supplier = UUID.randomUUID();
        UUID request = UUID.randomUUID();
        UUID approver = UUID.randomUUID();
        publish(new SupplierChanged(UUID.randomUUID(), organization, supplier, SupplierChanged.Change.UPDATED,
                "Bearings Ltd", "Bearings & Co", user));
        publish(new PurchaseRequestStatusChanged(UUID.randomUUID(), organization, request, 4, null,
                PurchaseRequestStatus.DRAFT, user, user, null));
        publish(new PurchaseRequestStatusChanged(UUID.randomUUID(), organization, request, 4,
                PurchaseRequestStatus.SUBMITTED, PurchaseRequestStatus.REJECTED, user, approver, "Too expensive"));

        assertThat(entries())
                .extracting(entry -> entry.get("entity_type") + " " + entry.get("action") + " "
                        + entry.get("actor_id") + " " + entry.get("changes"))
                .containsExactly(
                        "SUPPLIER SUPPLIER_UPDATED " + user
                                + " {\"name\": {\"after\": \"Bearings & Co\", \"before\": \"Bearings Ltd\"}}",
                        "PURCHASE_REQUEST CREATED " + user
                                + " {\"status\": {\"after\": \"DRAFT\", \"before\": null}}",
                        "PURCHASE_REQUEST STATUS_CHANGED " + approver
                                + " {\"status\": {\"after\": \"REJECTED\", \"before\": \"SUBMITTED\"}}");
        assertThat((String) entries().getLast().get("details")).contains("Too expensive", "\"number\": 4");
    }

    @Test
    void theActorOfAnEventWithoutOneIsTheLoggedInUser() {
        given(currentUser.current()).willReturn(Optional.of(new com.workix.identity.CurrentUser(user, organization,
                "manager@example.com", EnumSet.noneOf(Permission.class))));

        publish(new PriorityUpdated(UUID.randomUUID(), organization, UUID.randomUUID(), UUID.randomUUID(), null,
                WorkOrderPriority.HIGH, new BigDecimal("4.05"), "PRI-1.0", true));

        assertThat(entries()).singleElement().satisfies(entry -> assertThat(entry.get("actor_id")).isEqualTo(user));
    }

    @Test
    void anEventDeliveredTwiceIsRecordedOnce() {
        UserLoggedIn login = new UserLoggedIn(UUID.randomUUID(), organization, user);
        publish(login);
        publish(login);

        assertThat(entries()).hasSize(1);
    }

    @Test
    void entriesCannotBeChangedOrRemoved() {
        publish(new UserLoggedIn(UUID.randomUUID(), organization, user));

        // The database's own refusal is the root cause; Spring wraps it.
        assertThatThrownBy(() -> jdbc.update("update audit_log set action = 'NOTHING' where organization_id = ?",
                organization)).isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("delete from audit_log where organization_id = ?", organization))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("truncate audit_log")).isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("append-only");

        assertThat(entries()).singleElement()
                .satisfies(entry -> assertThat(entry.get("action")).isEqualTo("LOGIN_SUCCEEDED"));
    }

    @Test
    void theApplicationUserMayOnlyAddAndRead() {
        assertThat(jdbc.queryForList("""
                select privilege_type from information_schema.role_table_grants
                where table_name = 'audit_log' and grantee = current_user order by privilege_type""", String.class))
                .contains("INSERT", "SELECT")
                .doesNotContain("UPDATE", "DELETE", "TRUNCATE");
    }

    @Test
    void entriesOfOtherOrganizationsAreNotWrittenInThisOne() {
        UUID other = UUID.randomUUID();

        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> tx.executeWithoutResult(status ->
                events.publishEvent(new UserLoggedIn(UUID.randomUUID(), other, user)))))
                .isInstanceOf(IllegalStateException.class);
        assertThat(entries()).isEmpty();
    }
}
