package com.workix.workorder;

import com.workix.shared.error.ErrorCode;

/**
 * Error codes of the work order module.
 */
public enum WorkOrderErrorCode implements ErrorCode {

    /** 422: the equipment does not exist in the organization. */
    UNKNOWN_EQUIPMENT,
    /** 422: retired equipment gets no new work orders or technicians. */
    EQUIPMENT_RETIRED,
    /** 422: a technician named in the request does not exist in the organization. */
    UNKNOWN_TECHNICIAN,
    /** 422: a technician named in the request has been deactivated. */
    TECHNICIAN_INACTIVE,
    /** 422: a user named in the request may not execute work orders ({@code WORK_ORDER_EXECUTE}). */
    NOT_A_TECHNICIAN,
    /** 422: the lead technician cannot also be a helper. */
    LEAD_ALSO_HELPER,

    /** 422: the priority was calculated by the priority engine; it can only be overridden (US-07.2). */
    PRIORITY_IS_CALCULATED,
    /** 422: a hold for an "other" reason needs a note that says why. */
    HOLD_NOTE_REQUIRED,
    /** 422: a checklist task marked as not done needs a note that says why. */
    TASK_NOTE_REQUIRED,
    /** 422: the checklist task does not belong to the work order. */
    UNKNOWN_TASK,
    /** 422: every checklist task needs a result before the work can be completed. */
    CHECKLIST_INCOMPLETE,
    /** 422: labor hours must be recorded before the work can be completed. */
    LABOR_MISSING,
    /** 422: labor can only be recorded for technicians who are or were on the work order. */
    LABOR_TECHNICIAN_NOT_ON_ORDER,
    /** 422: labor cannot be recorded for a day that has not come yet. */
    LABOR_DATE_IN_FUTURE,
    /** 422: a technician cannot have more than 24 hours on one work order on one day. */
    LABOR_DAY_EXCEEDED,
    /** 422: the labor entry does not belong to the work order. */
    UNKNOWN_LABOR,
    /** 422: parts issued to the order must be returned or recorded as consumed before it is cancelled. */
    PARTS_NOT_SETTLED
}
