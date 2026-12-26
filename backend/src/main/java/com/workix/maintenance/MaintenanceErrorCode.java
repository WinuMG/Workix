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
    WORK_ORDER_ALREADY_OPEN
}
