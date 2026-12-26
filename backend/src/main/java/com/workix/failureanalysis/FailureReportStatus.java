package com.workix.failureanalysis;

/**
 * The status of a failure report (FR-05). It is never set by hand: it follows the report's corrective work order
 * (US-06.3).
 */
public enum FailureReportStatus {

    /** Nobody is repairing it: the work order waits for a technician or was cancelled. */
    REPORTED,

    /** The repair started; also while it is on hold, and again when the repair is rejected. */
    IN_REPAIR,

    /** The repair is done. It waits for the work order to be closed and for any required investigation. */
    RESOLVED,

    /** The work order is closed and any required investigation is complete. */
    CLOSED
}
