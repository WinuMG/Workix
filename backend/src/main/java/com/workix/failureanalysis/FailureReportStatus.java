package com.workix.failureanalysis;

/**
 * The status of a failure report (FR-05): REPORTED, IN_REPAIR, RESOLVED, CLOSED. New reports are REPORTED; the rest of
 * the flow follows the work order with US-06.3.
 */
public enum FailureReportStatus {

    REPORTED,
    IN_REPAIR,
    RESOLVED,
    CLOSED
}
