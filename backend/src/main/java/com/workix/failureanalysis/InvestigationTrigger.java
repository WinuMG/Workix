package com.workix.failureanalysis;

/** Why a failure investigation was opened (US-10.1, US-10.2). */
public enum InvestigationTrigger {

    /** Severity or safety risk of 4 or more (FR-05). */
    SEVERITY,
    /** The same kind of failure on the same equipment too often (US-10.1). */
    REPEAT_FAILURE,
    /** Opened by a maintenance manager. */
    MANUAL,
    /** A recommendation about the equipment was accepted (US-13.3); it covers no breakdown of its own. */
    RECOMMENDATION
}
