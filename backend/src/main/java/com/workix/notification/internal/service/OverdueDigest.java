package com.workix.notification.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.notification.internal.domain.NotificationTarget;
import com.workix.notification.internal.domain.NotificationType;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.workorder.OverdueMaintenance;
import com.workix.workorder.OverdueMaintenance.OverdueOrder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The daily email with all overdue preventive maintenance (US-11.3, sub-task 11.3.1), for each maintenance manager.
 * In the app every order is announced on its own ({@link NotificationRules#maintenanceOverdue}); by email that would
 * be too many. Runs in the organization's scope.
 */
@Service
class OverdueDigest {

    /** The rest is a click away; a longer email is not read. */
    static final int MAX_ITEMS = 30;

    private final OverdueMaintenance overdueMaintenance;
    private final EquipmentCatalog equipment;
    private final UserDirectory users;
    private final OrganizationSettingsLookup settings;
    private final EmailOutbox outbox;
    private final Clock clock;
    private final LocalTime sendAt;

    OverdueDigest(OverdueMaintenance overdueMaintenance, EquipmentCatalog equipment, UserDirectory users,
            OrganizationSettingsLookup settings, EmailOutbox outbox, Clock clock,
            @Value("${workix.notification.overdue-digest.send-at:07:00}") LocalTime sendAt) {
        this.overdueMaintenance = overdueMaintenance;
        this.equipment = equipment;
        this.users = users;
        this.settings = settings;
        this.outbox = outbox;
        this.clock = clock;
        this.sendAt = sendAt;
    }

    /**
     * Sends today's digest from 07:00 factory time on, once per person and day however often this runs; when the
     * application was down at that hour, the next run catches up. Without overdue maintenance there is no email.
     *
     * @return how many emails were added
     */
    @Transactional
    public int send() {
        ZonedDateTime now = clock.instant().atZone(settings.timeZone());
        if (now.toLocalTime().isBefore(sendAt)) {
            return 0;
        }
        LocalDate today = now.toLocalDate();
        List<OverdueOrder> overdue = overdueMaintenance.preventive(today, settings.pmGracePeriodDays());
        if (overdue.isEmpty()) {
            return 0;
        }
        return outbox.add(NotificationType.MAINTENANCE_OVERDUE, digestId(today), content(overdue, today),
                users.activeUsersWith(Permission.MAINTENANCE_PLAN_MANAGE).stream().map(UserSummary::id).toList());
    }

    private EmailContent content(List<OverdueOrder> overdue, LocalDate today) {
        List<OverdueOrder> listed = overdue.stream().limit(MAX_ITEMS).toList();
        Map<UUID, EquipmentSummary> machines = equipment.findAll(listed.stream().map(OverdueOrder::equipmentId).toList());
        Map<UUID, UserSummary> technicians = users.findUsers(
                listed.stream().map(OverdueOrder::leadTechnicianId).filter(Objects::nonNull).distinct().toList());
        boolean one = overdue.size() == 1;
        return new EmailContent(
                one ? "1 maintenance order is overdue" : overdue.size() + " maintenance orders are overdue",
                "This preventive maintenance should have been done before " + Wording.day(today)
                        + (one ? "." : ". The longest overdue comes first."),
                listed.stream().map(order -> {
                    UserSummary lead = order.leadTechnicianId() == null ? null
                            : technicians.get(order.leadTechnicianId());
                    return new EmailContent.Item(order.numberLabel() + " " + order.title(),
                            Wording.label(machines.get(order.equipmentId())) + ". Due on "
                                    + Wording.day(order.dueDate()) + ", " + daysAgo(order.dueDate(), today) + ". "
                                    + (lead == null ? "Nobody is assigned." : "Assigned to " + lead.fullName() + "."),
                            NotificationSender.path(NotificationTarget.WORK_ORDER, order.id()));
                }).toList(),
                overdue.size() - listed.size(), "Open the work orders", "/work-orders");
    }

    private static String daysAgo(LocalDate due, LocalDate today) {
        long days = ChronoUnit.DAYS.between(due, today);
        return days == 1 ? "yesterday" : days + " days ago";
    }

    /** There is no event behind the digest, so its id is derived from the day. */
    private static UUID digestId(LocalDate day) {
        return UUID.nameUUIDFromBytes(("overdue-digest:" + day).getBytes(StandardCharsets.UTF_8));
    }
}
