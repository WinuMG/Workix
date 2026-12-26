package com.workix.maintenance;

import com.workix.shared.error.ErrorCode;

/**
 * Error codes of the maintenance module.
 */
public enum MaintenanceErrorCode implements ErrorCode {

    /** 422: the equipment does not exist in the organization. */
    UNKNOWN_EQUIPMENT,
    /** 422: retired equipment cannot be scheduled. */
    EQUIPMENT_RETIRED,
    /** 422: a paused schedule creates no work orders; resume it first. */
    SCHEDULE_INACTIVE,
    /** 422: the schedule already has a work order that is not closed yet (one open order per schedule). */
    WORK_ORDER_ALREADY_OPEN,
    /** 422: a schedule by operating hours needs equipment with at least one meter reading. */
    EQUIPMENT_HAS_NO_METER,
    /** 422: days, weeks and months go up to 999; only operating hours can be longer. */
    INTERVAL_TOO_LONG,
    /** 422: a calendar schedule needs its first due date. */
    DUE_DATE_REQUIRED,
    /** 422: operating hours are always counted from the last completion, so the due basis cannot be FIXED. */
    HOURS_CANNOT_BE_FIXED
}
