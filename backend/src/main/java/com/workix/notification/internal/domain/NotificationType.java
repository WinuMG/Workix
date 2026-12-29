package com.workix.notification.internal.domain;

import com.workix.identity.Permission;

import java.util.Set;
import java.util.function.Predicate;

/**
 * What a notification is about (FR-11), which permissions make someone a possible recipient, and whether it is also
 * emailed to people who never chose (US-11.2).
 */
public enum NotificationType {

    /** A breakdown was reported; for maintenance managers. */
    BREAKDOWN_REPORTED(true, has(Permission.WORK_ORDER_MANAGE)),
    /**
     * A breakdown is Critical; for the factory manager. Maintenance managers already get the breakdown and its
     * Critical work order, so whoever manages work orders is left out.
     */
    CRITICAL_BREAKDOWN(true, has(Permission.REPORT_VIEW).and(has(Permission.FAILURE_READ))
            .and(has(Permission.WORK_ORDER_MANAGE).negate())),
    /** For the technicians who got a new place on a work order. */
    WORK_ORDER_ASSIGNED(true, has(Permission.WORK_ORDER_EXECUTE)),
    /** A work order became Critical; for maintenance managers and its lead technician. */
    CRITICAL_WORK_ORDER(true, has(Permission.WORK_ORDER_MANAGE).or(has(Permission.WORK_ORDER_EXECUTE))),
    /** A schedule created a preventive work order; for maintenance managers. */
    PREVENTIVE_ORDER_CREATED(true, has(Permission.MAINTENANCE_PLAN_MANAGE)),
    /** Preventive maintenance was not done in time; for maintenance managers. By email as one digest a day (US-11.3). */
    MAINTENANCE_OVERDUE(true, has(Permission.MAINTENANCE_PLAN_MANAGE)),
    /** A failure investigation was assigned; for its investigator. */
    INVESTIGATION_ASSIGNED(true, has(Permission.FAILURE_READ)),
    /** A rule recommends something; for maintenance managers, about spare parts for inventory managers. */
    RECOMMENDATION_CREATED(false, has(Permission.RECOMMENDATION_REVIEW).and(has(Permission.WORK_ORDER_MANAGE))
            .or(has(Permission.RECOMMENDATION_READ).and(has(Permission.INVENTORY_MANAGE)))),
    /** A spare part fell to its reorder level; for inventory managers. Only critical spares are emailed. */
    LOW_STOCK(true, has(Permission.INVENTORY_MANAGE)),
    /** A purchase request waits for a decision; for everyone who may approve it. */
    PURCHASE_REQUEST_SUBMITTED(true, has(Permission.PURCHASE_REQUEST_APPROVE)),
    /** A purchase request was approved or rejected; for its requester. */
    PURCHASE_REQUEST_DECIDED(true, has(Permission.PURCHASE_REQUEST_CREATE)),
    /** A report file made in the background is ready or failed (US-12.4); for whoever asked for it. */
    REPORT_EXPORT(false, has(Permission.REPORT_VIEW));

    private final boolean emailByDefault;
    private final Predicate<Set<Permission>> audience;

    NotificationType(boolean emailByDefault, Predicate<Set<Permission>> audience) {
        this.emailByDefault = emailByDefault;
        this.audience = audience;
    }

    /** Whether someone with these permissions can get this type at all. */
    public boolean concerns(Set<Permission> permissions) {
        return audience.test(permissions);
    }

    /** Whether it is emailed to someone who never chose. */
    public boolean emailByDefault() {
        return emailByDefault;
    }

    private static Predicate<Set<Permission>> has(Permission permission) {
        return permissions -> permissions.contains(permission);
    }
}
