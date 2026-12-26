package com.workix.notification.internal.service;

import com.workix.analytics.ReportExportFinished;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.failureanalysis.FailureReported;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.StockBelowMinimum;
import com.workix.notification.internal.domain.NotificationContent;
import com.workix.notification.internal.domain.NotificationTarget;
import com.workix.notification.internal.domain.NotificationType;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.workorder.OverdueMaintenance;
import com.workix.workorder.OverdueMaintenance.OverdueOrder;
import com.workix.workorder.WorkOrderAssigned;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderPriority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who is told what (FR-11, US-11.1): a breakdown goes to the maintenance managers, an assignment to the technicians
 * who got it, a Critical work order to the maintenance managers and its lead technician, overdue preventive
 * maintenance to the maintenance managers and low stock to the inventory managers. Recipients are found by
 * permission, never by role name. Runs in the organization's scope.
 */
@Service
class NotificationRules {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final NotificationSender sender;
    private final UserDirectory users;
    private final WorkOrderDirectory workOrders;
    private final EquipmentCatalog equipment;
    private final OverdueMaintenance overdueMaintenance;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    NotificationRules(NotificationSender sender, UserDirectory users, WorkOrderDirectory workOrders,
            EquipmentCatalog equipment, OverdueMaintenance overdueMaintenance, OrganizationSettingsLookup settings,
            Clock clock) {
        this.sender = sender;
        this.users = users;
        this.workOrders = workOrders;
        this.equipment = equipment;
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
                        + order.numberLabel() + " was created with " + name(order.priority()) + " priority.",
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
                    label(order.equipmentId()) + ", " + name(event.priority()) + " priority. You are "
                            + (lead ? "the lead technician." : "a helper."),
                    NotificationTarget.WORK_ORDER, order.id(), event.eventId()), List.of(technician));
        }
    }

    /**
     * A work order may have become Critical. The order itself decides: when it is no longer Critical, or already
     * finished, by the time this runs, nobody is alarmed.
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
    }

    @Transactional
    public void stockBelowMinimum(StockBelowMinimum event) {
        String unit = " " + event.unit();
        sender.send(new NotificationContent(NotificationType.LOW_STOCK, false,
                "Low stock: " + event.partNumber() + " " + event.partName(),
                quantity(event.available()) + unit + " available, the minimum is " + quantity(event.minimumStock())
                        + unit + ".",
                NotificationTarget.SPARE_PART, event.partId(), event.eventId()), active(Permission.INVENTORY_MANAGE));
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
     * factory's time zone. Each order is announced once per due date, however often this runs.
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
            sent += sender.send(new NotificationContent(NotificationType.MAINTENANCE_OVERDUE,
                    isCritical(order.priority()), "Maintenance overdue on " + label(machines.get(order.equipmentId())),
                    order.numberLabel() + " " + order.title() + " was due on " + DAY.format(order.dueDate()) + ".",
                    NotificationTarget.WORK_ORDER, order.id(), overdueEventId(order)), managers);
        }
        return sent;
    }

    /** There is no event behind overdue work, so its id is derived: a new due date makes a new notification. */
    static UUID overdueEventId(OverdueOrder order) {
        return UUID.nameUUIDFromBytes(("maintenance-overdue:" + order.id() + ":" + order.dueDate())
                .getBytes(StandardCharsets.UTF_8));
    }

    private List<UUID> active(Permission permission) {
        return users.activeUsersWith(permission).stream().map(UserSummary::id).toList();
    }

    private List<UUID> active(Collection<UUID> userIds) {
        return users.findUsers(userIds).values().stream().filter(UserSummary::active).map(UserSummary::id).toList();
    }

    private String label(UUID equipmentId) {
        return label(equipment.find(equipmentId).orElse(null));
    }

    private static String label(EquipmentSummary machine) {
        return machine == null ? "equipment" : machine.assetCode() + " " + machine.name();
    }

    private static boolean isCritical(WorkOrderPriority priority) {
        return priority == WorkOrderPriority.CRITICAL;
    }

    private static String name(WorkOrderPriority priority) {
        String lower = priority.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    /** {@code 2.500} becomes {@code 2.5}. */
    private static String quantity(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
