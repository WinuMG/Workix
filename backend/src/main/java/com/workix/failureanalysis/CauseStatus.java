package com.workix.failureanalysis;

/** What is known about a possible cause on a fishbone diagram (US-10.5). */
public enum CauseStatus {

    /** Suspected, not checked yet. */
    POSSIBLE,
    /** Checked: it contributed to the failure. */
    CONFIRMED,
    /** Checked: it did not. */
    RULED_OUT
}
