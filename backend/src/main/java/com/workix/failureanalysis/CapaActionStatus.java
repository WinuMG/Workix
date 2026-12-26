package com.workix.failureanalysis;

/** Where a corrective or preventive action is (US-10.4). */
public enum CapaActionStatus {

    OPEN,
    IN_PROGRESS,
    /** The owner says it is done; a maintenance manager checks that it worked. */
    DONE,
    /** Checked and it worked. */
    VERIFIED;

    /** Done as far as the investigation is concerned: done or verified. */
    public boolean isDone() {
        return this == DONE || this == VERIFIED;
    }
}
