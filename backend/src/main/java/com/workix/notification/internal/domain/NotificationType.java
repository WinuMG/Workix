package com.workix.notification.internal.domain;

import com.workix.identity.Permission;

import java.util.Set;

/** What a notification is about (FR-11), and which permissions make someone a possible recipient. */
public enum NotificationType {

    /** A breakdown was reported; for maintenance managers. */
    BREAKDOWN_REPORTED(Permission.WORK_ORDER_MANAGE),
    /** For the technicians who got a new place on a work order. */
    WORK_ORDER_ASSIGNED(Permission.WORK_ORDER_EXECUTE),
    /** A work order became Critical; for maintenance managers and its lead technician. */
    CRITICAL_WORK_ORDER(Permission.WORK_ORDER_MANAGE, Permission.WORK_ORDER_EXECUTE),
    /** Preventive maintenance was not done in time; for maintenance managers. */
    MAINTENANCE_OVERDUE(Permission.MAINTENANCE_PLAN_MANAGE),
    /** A spare part fell to its reorder level; for inventory managers. */
    LOW_STOCK(Permission.INVENTORY_MANAGE),
    /** A report file made in the background is ready or failed (US-12.4); for whoever asked for it. */
    REPORT_EXPORT(Permission.REPORT_VIEW);

    private final Set<Permission> audience;

    NotificationType(Permission... audience) {
        this.audience = Set.of(audience);
    }

    /** Whether someone with these permissions can get this type at all. */
    public boolean concerns(Set<Permission> permissions) {
        return audience.stream().anyMatch(permissions::contains);
    }
}
