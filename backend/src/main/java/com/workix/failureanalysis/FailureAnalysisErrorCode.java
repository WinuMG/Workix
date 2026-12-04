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
    FAILURE_TIME_IN_FUTURE,
    /** 422: the downtime would overlap another downtime period of the same equipment. */
    DOWNTIME_OVERLAP,
    /** 422: a downtime start or end is in the future. */
    DOWNTIME_TIME_IN_FUTURE,
    /** 422: a downtime period must end after it starts. */
    DOWNTIME_ENDS_BEFORE_START,
    /** 422: a downtime event is split at a moment inside its period only. */
    SPLIT_OUTSIDE_PERIOD,
    /** 422: the reason OTHER needs a note saying what happened. */
    DOWNTIME_NOTE_REQUIRED,
    /** 422: the linked breakdown report does not exist in the organization. */
    UNKNOWN_FAILURE_REPORT,
    /** 422: the linked work order does not exist in the organization. */
    UNKNOWN_WORK_ORDER,
    /** 422: a linked breakdown report or work order is about other equipment than the downtime. */
    LINK_TO_OTHER_EQUIPMENT
}
