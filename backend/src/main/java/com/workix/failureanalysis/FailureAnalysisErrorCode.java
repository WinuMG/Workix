package com.workix.failureanalysis;

import com.workix.shared.error.ErrorCode;

/** Error codes of the failure analysis module. */
public enum FailureAnalysisErrorCode implements ErrorCode {

    /** 422: the equipment does not exist in the organization. */
    UNKNOWN_EQUIPMENT,
    /** 422: retired equipment cannot break down; it is out of service. */
    EQUIPMENT_RETIRED,
    /** 422: the component does not exist on that equipment. */
    UNKNOWN_COMPONENT,
    /** 422: the component was deactivated. */
    COMPONENT_INACTIVE,
    /** 422: the failure time is in the future. */
    FAILURE_TIME_IN_FUTURE
}
