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
    LEAD_ALSO_HELPER
}
