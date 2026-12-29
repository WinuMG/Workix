package com.workix.notification.internal.service;

import com.workix.analytics.ReportExportFinished;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.failureanalysis.FailureReported;
import com.workix.failureanalysis.InvestigationAssigned;
import com.workix.failureanalysis.InvestigationDirectory;
import com.workix.failureanalysis.InvestigationDirectory.InvestigationSummary;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.CriticalSpares;
import com.workix.inventory.CriticalSpares.SpareStock;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.PurchaseRequestStatusChanged;
import com.workix.inventory.StockBelowMinimum;
import com.workix.notification.internal.domain.NotificationContent;
import com.workix.notification.internal.domain.NotificationTarget;
import com.workix.notification.internal.domain.NotificationType;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.recommendation.RecommendationGenerated;
import com.workix.recommendation.RecommendationSubject;
import com.workix.workorder.OverdueMaintenance;
import com.workix.workorder.OverdueMaintenance.OverdueOrder;
import com.workix.workorder.WorkOrderAssigned;
import com.workix.workorder.WorkOrderCreated;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderPriority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who is told what (FR-11, US-11.1, US-11.2); {@link NotificationType} says who each type is for. Recipients are found
 * by permission, never by role name. Runs in the organization's scope.
 */
@Service
class NotificationRules {

    private final NotificationSender sender;
    private final UserDirectory users;
    private final WorkOrderDirectory workOrders;
    private final EquipmentCatalog equipment;
    private final InvestigationDirectory investigations;
    private final CriticalSpares spares;
    private final OverdueMaintenance overdueMaintenance;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    NotificationRules(NotificationSender sender, UserDirectory users, WorkOrderDirectory workOrders,
            EquipmentCatalog equipment, InvestigationDirectory investigations, CriticalSpares spares,
            OverdueMaintenance overdueMaintenance, OrganizationSettingsLookup settings, Clock clock) {
        this.sender = sender;
        this.users = users;
        this.workOrders = workOrders;
        this.equipment = equipment;
        this.investigations = investigations;
        this.spares = spares;
        this.overdueMaintenance = overdueMaintenance;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional
    public void breakdownReported(FailureReported event) {
        WorkOrderSummary order = workOrders.find(event.workOrderId()).orElse(null);
        if (order == null) {
            return;
        }
        sender.send(new NotificationContent(NotificationType.BREAKDOWN_REPORTED, isCritical(order.priority()),
                "Breakdown on " + label(event.equipmentId()),
                (event.equipmentStopped() ? "The equipment has stopped. " : "The equipment is still running. ")
                        + order.numberLabel() + " was created with " + Wording.name(order.priority()) + " priority.",
                NotificationTarget.WORK_ORDER, order.id(), event.eventId()), active(Permission.WORK_ORDER_MANAGE));
    }

    /** Only the technicians who are new on the order; those who keep their place already know. */
    @Transactional
    public void workOrderAssigned(WorkOrderAssigned event) {
        WorkOrderSummary order = workOrders.find(event.workOrderId()).orElse(null);
        if (order == null) {
            return;
        }
        for (UUID technician : active(event.newlyAssignedTechnicianIds())) {
            boolean lead = technician.equals(event.leadTechnicianId());
            sender.send(new NotificationContent(NotificationType.WORK_ORDER_ASSIGNED, isCritical(event.priority()),
                    order.numberLabel() + " was assigned to you",
                    label(order.equipmentId()) + ", " + Wording.name(event.priority()) + " priority. You are "
                            + (lead ? "the lead technician." : "a helper."),
                    NotificationTarget.WORK_ORDER, order.id(), event.eventId()), List.of(technician));
        }
    }

    /**
     * A work order may have become Critical. The order itself decides: when it is no longer Critical, or already
     * finished, by the time this runs, nobody is alarmed. When it repairs a breakdown, the factory manager is told
     * too; a breakdown gets its priority right after it was reported, so this is where it turns out to be Critical.
     */
    @Transactional
    public void workOrderBecameCritical(UUID eventId, UUID workOrderId) {
        WorkOrderSummary order = workOrders.find(workOrderId).orElse(null);
        if (order == null || !isCritical(order.priority()) || !order.status().isUnfinished()) {
            return;
        }
        Set<UUID> recipients = new LinkedHashSet<>(active(Permission.WORK_ORDER_MANAGE));
        if (order.leadTechnicianId() != null) {
            recipients.addAll(active(List.of(order.leadTechnicianId())));
        }
        sender.send(new NotificationContent(NotificationType.CRITICAL_WORK_ORDER, true,
                order.numberLabel() + " has Critical priority",
                label(order.equipmentId()) + (order.leadTechnicianId() == null
                        ? ". Nobody is assigned yet." : ". It should be worked on first."),
                NotificationTarget.WORK_ORDER, order.id(), eventId), recipients);
        if (order.failureReportId() != null) {
            sender.send(new NotificationContent(NotificationType.CRITICAL_BREAKDOWN, true,
                    "Critical breakdown on " + label(order.equipmentId()),
                    order.numberLabel() + " has Critical priority" + (order.leadTechnicianId() == null
                            ? ". Nobody is assigned yet." : " and a technician is assigned."),
                    NotificationTarget.FAILURE_REPORT, order.failureReportId(),
                    derivedId("critical-breakdown:" + order.failureReportId())),
                    concerned(NotificationType.CRITICAL_BREAKDOWN, Permission.REPORT_VIEW));
        }
    }

    /** A schedule created the order (US-08.2), so no person knows about it yet. */
    @Transactional
    public void preventiveOrderCreated(WorkOrderCreated event) {
        WorkOrderSummary order = workOrders.find(event.workOrderId()).orElse(null);
        if (order == null || !order.status().isUnfinished()) {
            return;
        }
        sender.send(new NotificationContent(NotificationType.PREVENTIVE_ORDER_CREATED, isCritical(order.priority()),
                "Preventive maintenance planned for " + label(order.equipmentId()),
                order.numberLabel() + " was created by its schedule"
                        + (order.dueDate() == null ? "" : " and is due on " + Wording.day(order.dueDate())) + "."
                        + (order.leadTechnicianId() == null ? " Nobody is assigned yet." : ""),
                NotificationTarget.WORK_ORDER, order.id(), event.eventId()),
                active(Permission.MAINTENANCE_PLAN_MANAGE));
    }

    @Transactional
    public void investigationAssigned(InvestigationAssigned event) {
        InvestigationSummary investigation =
                investigations.findAll(List.of(event.investigationId())).get(event.investigationId());
        if (investigation == null) {
            return;
        }
        sender.send(new NotificationContent(NotificationType.INVESTIGATION_ASSIGNED, false,
                investigation.numberLabel() + " was assigned to you",
                "Find out why " + label(investigation.equipmentId()) + " failed"
                        + (event.dueDate() == null ? "." : ", by " + Wording.day(event.dueDate()) + "."),
                NotificationTarget.INVESTIGATION, event.investigationId(), event.eventId()),
                active(List.of(event.investigatorId())));
    }

    /** Whoever plans maintenance decides about equipment, the inventory managers about spare parts (FR-11). */
    @Transactional
    public void recommendationCreated(RecommendationGenerated event) {
        sender.send(new NotificationContent(NotificationType.RECOMMENDATION_CREATED, isCritical(event.priority()),
                "New recommendation, " + Wording.name(event.priority()) + " priority", event.summary(),
                NotificationTarget.RECOMMENDATION, event.recommendationId(), event.eventId()),
                concerned(NotificationType.RECOMMENDATION_CREATED,
                        event.subject() == RecommendationSubject.SPARE_PART ? Permission.INVENTORY_MANAGE
                                : Permission.WORK_ORDER_MANAGE));
    }

    /** A submitted purchase request goes to the approvers, the decision to the requester (US-09.4). */
    @Transactional
    public void purchaseRequestChanged(PurchaseRequestStatusChanged event) {
        String label = "PR-%06d".formatted(event.number());
        String note = event.reason() == null || event.reason().isBlank() ? "" : " " + Wording.note(event.reason());
        if (event.newStatus() == PurchaseRequestStatus.SUBMITTED) {
            // Nobody decides about a request they made or submitted themselves.
            List<UUID> approvers = active(Permission.PURCHASE_REQUEST_APPROVE).stream()
                    .filter(id -> !id.equals(event.requestedBy()) && !id.equals(event.changedBy())).toList();
            sender.send(new NotificationContent(NotificationType.PURCHASE_REQUEST_SUBMITTED, false,
                    label + " is waiting for your approval", "Requested by " + personName(event.requestedBy()) + ".",
                    NotificationTarget.PURCHASE_REQUEST, event.purchaseRequestId(), event.eventId()), approvers);
        } else if (event.newStatus() == PurchaseRequestStatus.APPROVED
                || event.newStatus() == PurchaseRequestStatus.REJECTED) {
            boolean approved = event.newStatus() == PurchaseRequestStatus.APPROVED;
            sender.send(new NotificationContent(NotificationType.PURCHASE_REQUEST_DECIDED, false,
                    label + (approved ? " was approved" : " was rejected"),
                    (approved ? "Approved by " : "Rejected by ") + personName(event.changedBy()) + "." + note,
                    NotificationTarget.PURCHASE_REQUEST, event.purchaseRequestId(), event.eventId()),
                    active(List.of(event.requestedBy())));
        }
    }

    /** By email only about critical spares (FR-11). */
    @Transactional
    public void stockBelowMinimum(StockBelowMinimum event) {
        String unit = " " + event.unit();
        NotificationContent content = new NotificationContent(NotificationType.LOW_STOCK, false,
                "Low stock: " + event.partNumber() + " " + event.partName(),
                Wording.quantity(event.available()) + unit + " available, the minimum is " + Wording.quantity(event.minimumStock())
                        + unit + ".",
                NotificationTarget.SPARE_PART, event.partId(), event.eventId());
        List<UUID> managers = active(Permission.INVENTORY_MANAGE);
        if (spares.find(event.partId()).map(SpareStock::critical).orElse(false)) {
            sender.send(content, managers);
        } else {
            sender.sendInApp(content, managers);
        }
    }

    /** Only the user who asked for the file: nobody else can open it. */
    @Transactional
    public void reportExportFinished(ReportExportFinished event) {
        sender.send(new NotificationContent(NotificationType.REPORT_EXPORT, false,
                event.report() + (event.ready() ? " report is ready" : " report could not be made"),
                event.summary() + (event.ready() ? ". Download the file from the reports page."
                        : ". Request the file again; if it keeps failing, choose a shorter period."),
                NotificationTarget.REPORT_EXPORT, event.exportId(), event.eventId()),
                active(List.of(event.requestedBy())));
    }

    /**
     * Tells the maintenance managers about preventive orders whose due date plus grace period has passed in the
     * factory's time zone. Each order is announced once per due date, however often this runs. By email they come
     * together, once a day ({@link OverdueDigest}).
     */
    @Transactional
    public int maintenanceOverdue() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), settings.timeZone());
        List<OverdueOrder> overdue = overdueMaintenance.preventive(today, settings.pmGracePeriodDays());
        if (overdue.isEmpty()) {
            return 0;
        }
        List<UUID> managers = active(Permission.MAINTENANCE_PLAN_MANAGE);
        Map<UUID, EquipmentSummary> machines =
                equipment.findAll(overdue.stream().map(OverdueOrder::equipmentId).toList());
        int sent = 0;
        for (OverdueOrder order : overdue) {
            sent += sender.sendInApp(new NotificationContent(NotificationType.MAINTENANCE_OVERDUE,
                    isCritical(order.priority()), "Maintenance overdue on " + Wording.label(machines.get(order.equipmentId())),
                    order.numberLabel() + " " + order.title() + " was due on " + Wording.day(order.dueDate()) + ".",
                    NotificationTarget.WORK_ORDER, order.id(), overdueEventId(order)), managers);
        }
        return sent;
    }

    /** There is no event behind overdue work, so its id is derived: a new due date makes a new notification. */
    static UUID overdueEventId(OverdueOrder order) {
        return derivedId("maintenance-overdue:" + order.id() + ":" + order.dueDate());
    }

    private static UUID derivedId(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    /** The people a type is for among those with the permission. */
    private List<UUID> concerned(NotificationType type, Permission permission) {
        return users.activeUsersWith(permission).stream().filter(user -> type.concerns(user.permissions()))
                .map(UserSummary::id).toList();
    }

    private String personName(UUID userId) {
        UserSummary user = userId == null ? null : users.findUsers(List.of(userId)).get(userId);
        return user == null ? "somebody" : user.fullName();
    }

    private List<UUID> active(Permission permission) {
        return users.activeUsersWith(permission).stream().map(UserSummary::id).toList();
    }

    private List<UUID> active(Collection<UUID> userIds) {
        return users.findUsers(userIds).values().stream().filter(UserSummary::active).map(UserSummary::id).toList();
    }

    private String label(UUID equipmentId) {
        return Wording.label(equipment.find(equipmentId).orElse(null));
    }

    private static boolean isCritical(WorkOrderPriority priority) {
        return priority == WorkOrderPriority.CRITICAL;
    }
}
