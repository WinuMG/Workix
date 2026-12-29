package com.workix.audit.internal;

import com.workix.analytics.ReportExportFinished;
import com.workix.analytics.ReportExportRequested;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.equipment.MeterReadingRecorded;
import com.workix.failureanalysis.FailureReportStatusChanged;
import com.workix.failureanalysis.FailureReported;
import com.workix.failureanalysis.InvestigationCauseReviewed;
import com.workix.failureanalysis.InvestigationEffectivenessChecked;
import com.workix.failureanalysis.InvestigationReopened;
import com.workix.identity.LoginFailed;
import com.workix.identity.PermissionDenied;
import com.workix.identity.RefreshTokenReuseDetected;
import com.workix.identity.RoleChanged;
import com.workix.identity.UserActivated;
import com.workix.identity.UserDeactivated;
import com.workix.identity.UserLoggedIn;
import com.workix.identity.UserRolesChanged;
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
import com.workix.recommendation.RecommendationStatusChanged;
import com.workix.recommendation.RecommendationSubject;
import com.workix.workorder.WorkOrderAssigned;
import com.workix.workorder.WorkOrderCreated;
import com.workix.workorder.WorkOrderStatusChanged;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.TreeSet;

/**
 * Writes an audit entry for every state change other modules announce (US-14.1, sub-task 14.1.2): logins and refused
 * logins, role and user changes, organization settings, equipment status, work orders, priorities, breakdown
 * reports, suppliers, purchase requests, recommendations and report exports, plus permission denials and refresh-token reuse (14.1.4).
 * <p>
 * These are synchronous listeners, unlike the {@code @ApplicationModuleListener}s elsewhere: the entry is written in
 * the same transaction as the change, so a change is never saved without its entry (and an entry never without its
 * change), and the request's IP address and id are still at hand. A listener failure therefore fails the change,
 * which is what an audit trail needs. The organization scope is set from the event, like for every listener.
 */
@Component
class AuditEventListeners {

    static final String REPORT_EXPORT = "REPORT_EXPORT";
    static final String USER = "USER";
    static final String ROLE = "ROLE";
    static final String ORGANIZATION = "ORGANIZATION";
    static final String EQUIPMENT = "EQUIPMENT";
    static final String WORK_ORDER = "WORK_ORDER";
    static final String FAILURE_REPORT = "FAILURE_REPORT";
    static final String INVESTIGATION = "INVESTIGATION";
    static final String MAINTENANCE_SCHEDULE = "MAINTENANCE_SCHEDULE";
    static final String MAINTENANCE_TEAM = "MAINTENANCE_TEAM";
    static final String RECOMMENDATION = "RECOMMENDATION";
    static final String SUPPLIER = "SUPPLIER";
    static final String PURCHASE_REQUEST = "PURCHASE_REQUEST";

    private final AuditLog log;

    AuditEventListeners(AuditLog log) {
        this.log = log;
    }

    // --- Identity -------------------------------------------------------------------------------------------------

    @EventListener
    void on(UserLoggedIn event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), USER, event.userId(), "LOGIN_SUCCEEDED")
                .actor(event.userId())
                .build());
    }

    /** The actor stays empty: whoever typed the password is not known to be the user. */
    @EventListener
    void on(LoginFailed event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), USER, event.userId(), "LOGIN_FAILED")
                .detail("reason", event.reason())
                .build());
    }

    @EventListener
    void on(RefreshTokenReuseDetected event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), USER, event.userId(),
                        "REFRESH_TOKEN_REUSED")
                .detail("sessionId", event.sessionId())
                .detail("outcome", "SESSION_REVOKED")
                .build());
    }

    @EventListener
    void on(PermissionDenied event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), USER, event.userId(), "PERMISSION_DENIED")
                .actor(event.userId())
                .detail("method", event.method())
                .detail("path", event.path())
                .build());
    }

    @EventListener
    void on(RoleChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), ROLE, event.roleId(),
                        "ROLE_" + event.change().name())
                .actor(event.changedBy())
                .change("permissions", names(event.previousPermissions()), names(event.newPermissions()))
                .detail("roleCode", event.roleCode())
                .build());
    }

    @EventListener
    void on(UserRolesChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), USER, event.userId(), "USER_ROLES_CHANGED")
                .actor(event.changedBy())
                .change("roles", event.previousRoles(), event.newRoles())
                .build());
    }

    @EventListener
    void on(UserDeactivated event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), USER, event.userId(), "USER_DEACTIVATED")
                .actor(event.deactivatedBy())
                .change("active", true, false)
                .build());
    }

    @EventListener
    void on(UserActivated event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), USER, event.userId(), "USER_ACTIVATED")
                .actor(event.activatedBy())
                .change("active", false, true)
                .build());
    }

    // --- Organization ---------------------------------------------------------------------------------------------

    @EventListener
    void on(OrganizationSettingsChanged event) {
        AuditEntry.Builder entry = AuditEntry.of(event.eventId(), event.organizationId(), ORGANIZATION,
                event.organizationId(), "SETTINGS_CHANGED").actor(event.changedBy());
        Set<String> fields = new TreeSet<>(event.previousValues().keySet());
        fields.addAll(event.newValues().keySet());
        fields.forEach(field -> entry.change(field, event.previousValues().get(field), event.newValues().get(field)));
        log.append(entry.build());
    }

    @EventListener
    void on(MaintenanceTeamChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), MAINTENANCE_TEAM, event.teamId(),
                        "TEAM_" + event.change().name())
                .actor(event.changedBy())
                .change("name", event.previousName(), event.name())
                .detail("teamName", event.name())
                .build());
    }

    /** About the team, with the employee in the details, so a team's entries show its whole history. */
    @EventListener
    void on(TeamMembershipChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), MAINTENANCE_TEAM, event.teamId(),
                        event.joined() ? "TEAM_MEMBER_ADDED" : "TEAM_MEMBER_REMOVED")
                .actor(event.changedBy())
                .detail("teamName", event.teamName())
                .detail("employeeId", event.userId())
                .build());
    }

    @EventListener
    void on(EmployeeDepartmentChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), USER, event.userId(), "DEPARTMENT_CHANGED")
                .actor(event.changedBy())
                .change("department", event.previousDepartment(), event.department())
                .build());
    }

    // --- Equipment ------------------------------------------------------------------------------------------------

    /** Manual and automatic changes alike (US-04.4: "every status change is recorded"). */
    @EventListener
    void on(EquipmentStatusChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), EQUIPMENT, event.equipmentId(),
                        "STATUS_CHANGED")
                .actor(event.changedBy())
                .change("status", event.previousStatus(), event.newStatus())
                .detail("assetCode", event.assetCode())
                .detail("reason", event.reason())
                .build());
    }

    /** A lower reading is only possible when the meter was replaced (US-04.3). */
    @EventListener
    void on(MeterReadingRecorded event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), EQUIPMENT, event.equipmentId(),
                        "METER_READING_RECORDED")
                .actor(event.recordedBy())
                .change("meterReading", event.previousReading(), event.reading())
                .detail("assetCode", event.assetCode())
                .detail("readAt", event.readAt())
                .detail("meterReplaced", event.meterReplaced())
                .build());
    }

    // --- Work orders and priorities -------------------------------------------------------------------------------

    @EventListener
    void on(WorkOrderCreated event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), WORK_ORDER, event.workOrderId(), "CREATED")
                .actor(event.createdBy())
                .change("priority", null, event.priority())
                .detail("number", event.number())
                .detail("type", event.type())
                .detail("source", event.source())
                .detail("equipmentId", event.equipmentId())
                .detail("failureReportId", event.failureReportId())
                .detail("scheduleId", event.scheduleId())
                .build());
    }

    @EventListener
    void on(WorkOrderStatusChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), WORK_ORDER, event.workOrderId(),
                        "STATUS_CHANGED")
                .actor(event.changedBy())
                .change("status", event.previousStatus(), event.newStatus())
                .detail("reason", event.reason())
                .build());
    }

    @EventListener
    void on(WorkOrderAssigned event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), WORK_ORDER, event.workOrderId(),
                        event.reassignment() ? "REASSIGNED" : "ASSIGNED")
                .actor(event.assignedBy())
                .change("leadTechnicianId", event.previousLeadTechnicianId(), event.leadTechnicianId())
                .detail("helperIds", event.helperIds())
                .detail("number", event.number())
                .build());
    }

    /** Every calculation, including automatic recalculations; the actor is the user of the request, if any. */
    @EventListener
    void on(PriorityUpdated event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), WORK_ORDER, event.workOrderId(),
                        "PRIORITY_CALCULATED")
                .change("priority", event.previousPriority(), event.priority())
                .detail("score", event.score())
                .detail("algorithmVersion", event.algorithmVersion())
                .detail("assessmentId", event.assessmentId())
                .detail("applied", event.applied())
                .build());
    }

    // --- Maintenance ------------------------------------------------------------------------------------------------

    /** Created, changed, paused, resumed, or moved to its next due date when its work order was closed (US-08). */
    @EventListener
    void on(MaintenanceScheduleChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), MAINTENANCE_SCHEDULE, event.scheduleId(),
                        "SCHEDULE_" + event.change().name())
                .actor(event.changedBy())
                .change("nextDueDate", event.previousDueDate(), event.nextDueDate())
                .detail("title", event.title())
                .detail("equipmentId", event.equipmentId())
                .detail("workOrderId", event.workOrderId())
                .build());
    }

    /** A manager's override of the calculated priority (US-07.2), or its removal, with the reason. */
    @EventListener
    void on(PriorityOverridden event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), WORK_ORDER, event.workOrderId(),
                        event.removed() ? "PRIORITY_OVERRIDE_REMOVED" : "PRIORITY_OVERRIDDEN")
                .actor(event.overriddenBy())
                .change("priority", event.previousPriority(), event.priority())
                .detail("reason", event.reason())
                .detail("calculatedPriority", event.calculatedPriority())
                .detail("score", event.score())
                .detail("overrideId", event.overrideId())
                .build());
    }

    // --- Failure analysis -----------------------------------------------------------------------------------------

    /** A possible cause on the fishbone diagram was confirmed, ruled out or opened again (US-10.5). */
    @EventListener
    void on(InvestigationCauseReviewed event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), INVESTIGATION, event.investigationId(),
                        "CAUSE_REVIEWED")
                .actor(event.reviewedBy())
                .change("causeStatus", event.previousStatus(), event.newStatus())
                .detail("number", event.number())
                .detail("causeId", event.causeId())
                .detail("heading", event.heading())
                .build());
    }

    @EventListener
    void on(FailureReported event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), FAILURE_REPORT, event.failureReportId(),
                        "REPORTED")
                .actor(event.reportedBy())
                .detail("number", event.number())
                .detail("equipmentId", event.equipmentId())
                .detail("componentId", event.componentId())
                .detail("category", event.category())
                .detail("severity", event.severity())
                .detail("productionImpact", event.productionImpact())
                .detail("safetyRisk", event.safetyRisk())
                .detail("equipmentStopped", event.equipmentStopped())
                .detail("workOrderId", event.workOrderId())
                .build());
    }

    @EventListener
    void on(FailureReportStatusChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), FAILURE_REPORT, event.failureReportId(),
                        "STATUS_CHANGED")
                .actor(event.changedBy())
                .change("status", event.previousStatus(), event.newStatus())
                .detail("number", event.number())
                .detail("workOrderId", event.workOrderId())
                .build());
    }

    /** By a manager, after an action that did not work, or by the effectiveness check (then without an actor). */
    @EventListener
    void on(InvestigationReopened event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), INVESTIGATION, event.investigationId(),
                        "INVESTIGATION_REOPENED")
                .actor(event.reopenedBy())
                .change("status", "COMPLETED", "IN_PROGRESS")
                .detail("number", event.number())
                .detail("reason", event.reason())
                .detail("capaActionId", event.capaActionId())
                .build());
    }

    /** The scheduled check found out whether a completed investigation solved the problem (US-10.6). */
    @EventListener
    void on(InvestigationEffectivenessChecked event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), INVESTIGATION, event.investigationId(),
                        "EFFECTIVENESS_CHECKED")
                .detail("number", event.number())
                .detail("outcome", event.outcome())
                .detail("failureReportId", event.failureReportId())
                .build());
    }

    // --- Purchasing -----------------------------------------------------------------------------------------------

    @EventListener
    void on(SupplierChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), SUPPLIER, event.supplierId(),
                        "SUPPLIER_" + event.change().name())
                .actor(event.changedBy())
                .change("name", event.previousName(), event.name())
                .detail("supplierName", event.name())
                .build());
    }

    /** Drafted, submitted, decided about, ordered, received, closed or cancelled (US-09.4). */
    @EventListener
    void on(PurchaseRequestStatusChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), PURCHASE_REQUEST,
                        event.purchaseRequestId(), event.previousStatus() == null ? "CREATED" : "STATUS_CHANGED")
                .actor(event.changedBy())
                .change("status", event.previousStatus(), event.newStatus())
                .detail("number", event.number())
                .detail("requestedBy", event.requestedBy())
                .detail("reason", event.reason())
                .build());
    }

    // --- Recommendations ------------------------------------------------------------------------------------------

    /** A rule recommended something (US-13.1), so without an actor. */
    @EventListener
    void on(RecommendationGenerated event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), RECOMMENDATION, event.recommendationId(),
                        "RECOMMENDATION_GENERATED")
                .detail("number", event.number())
                .detail("rule", event.rule())
                .detail("priority", event.priority())
                .detail("summary", event.summary())
                .detail(event.subject() == RecommendationSubject.EQUIPMENT ? "equipmentId" : "partId",
                        event.subjectId())
                .build());
    }

    /** Accepted or rejected by someone, or completed or expired by the application, then without an actor (US-13.2). */
    @EventListener
    void on(RecommendationStatusChanged event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), RECOMMENDATION, event.recommendationId(),
                        "STATUS_CHANGED")
                .actor(event.changedBy())
                .change("status", event.previousStatus(), event.newStatus())
                .detail("number", event.number())
                .detail("rule", event.rule())
                .detail("reason", event.reason())
                .build());
    }

    /** Someone took data out of the system (US-12.4). */
    @EventListener
    void on(ReportExportRequested event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), REPORT_EXPORT, event.exportId(),
                        "REPORT_REQUESTED")
                .actor(event.requestedBy())
                .detail("report", event.report())
                .detail("format", event.format())
                .build());
    }

    /** The application made the file, or could not, so without an actor. */
    @EventListener
    void on(ReportExportFinished event) {
        log.append(AuditEntry.of(event.eventId(), event.organizationId(), REPORT_EXPORT, event.exportId(),
                        event.ready() ? "REPORT_READY" : "REPORT_FAILED")
                .detail("report", event.report())
                .detail("summary", event.summary())
                .build());
    }

    private static Set<String> names(Set<? extends Enum<?>> values) {
        Set<String> names = new TreeSet<>();
        values.forEach(value -> names.add(value.name()));
        return names;
    }
}
