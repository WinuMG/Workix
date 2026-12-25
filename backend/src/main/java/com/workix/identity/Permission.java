package com.workix.identity;

/**
 * Every permission in the system, following the access matrix in section 5.2 of the specification
 * ({@code docs/access-matrix.md}). The backend checks these, never role names: a role is only a bundle of
 * permissions stored in the database ({@code role_permission}), so access can change without code changes.
 * <p>
 * Protect an endpoint or service method with {@link RequiresPermission}:
 * <pre>{@code
 * @RequiresPermission(Permission.EQUIPMENT_MANAGE)
 * EquipmentDto create(...)
 * }</pre>
 * Some matrix entries are limited to the user's own records ("own", "assigned", "stock"). The permission only
 * opens the feature; the owning module must also check the record, for example that a technician only executes
 * work orders assigned to them.
 * <p>
 * The enum name is the authority in the access token and the {@code permission.code} in the database.
 * Adding a permission needs a migration that inserts it and grants it to the right roles; a test fails if the
 * enum and the database disagree. The frontend keeps the same list in {@code src/auth/permissions.ts}.
 */
public enum Permission {

    /** View organization structure and settings (departments, locations, time zone, currency). Every role. */
    ORGANIZATION_READ,
    /** Manage organization settings, departments and locations. */
    ORGANIZATION_MANAGE,
    /** Manage users. */
    USER_MANAGE,
    /** Change which permissions each role has (specification 5.1: "roles and access"). */
    ROLE_MANAGE,
    /** View audit logs. */
    AUDIT_READ,

    /** View equipment (read-only part of "Register and edit equipment"). */
    EQUIPMENT_READ,
    /** Register and edit equipment. */
    EQUIPMENT_MANAGE,
    /** Record meter readings. */
    METER_READING_RECORD,
    /** Report a breakdown. */
    BREAKDOWN_REPORT,
    /** Manage preventive maintenance schedules (specification 5.1, Maintenance Manager). */
    MAINTENANCE_PLAN_MANAGE,

    /** View work orders (needed by everyone who works on them). */
    WORK_ORDER_READ,
    /** Create and assign work orders. */
    WORK_ORDER_MANAGE,
    /** Execute work orders: start, hold, complete. Technicians: own work orders only. */
    WORK_ORDER_EXECUTE,
    /** Verify and close work orders. */
    WORK_ORDER_CLOSE,
    /** Override priority. */
    PRIORITY_OVERRIDE,

    /** View failure investigations and CAPA. Technicians: assigned investigations only. */
    FAILURE_READ,
    /** Run failure investigations and CAPA. */
    FAILURE_INVESTIGATE,
    /** View equipment downtime (US-06.2). */
    DOWNTIME_READ,
    /** Record, close, split and correct equipment downtime (US-06.2). */
    DOWNTIME_MANAGE,

    /** View spare parts and stock. */
    INVENTORY_READ,
    /** Manage spare parts and stock (including suppliers). */
    INVENTORY_MANAGE,
    /** Create purchase requests. */
    PURCHASE_REQUEST_CREATE,
    /** Approve purchase requests. */
    PURCHASE_REQUEST_APPROVE,

    /** View recommendations. Inventory Manager: stock recommendations only. */
    RECOMMENDATION_READ,
    /** Review recommendations (accept or dismiss). */
    RECOMMENDATION_REVIEW,

    /** View dashboards; what each role sees on them is limited to its own area. */
    DASHBOARD_VIEW,
    /** View full reports and analytics. */
    REPORT_VIEW
}
