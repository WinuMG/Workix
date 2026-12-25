package com.workix.failureanalysis;

/** Where a failure investigation is (US-10.2). */
public enum InvestigationStatus {

    /** Opened, nobody has worked on it yet. */
    OPEN,
    /** Assigned or being worked on; also again after it was reopened. */
    IN_PROGRESS,
    /** The root cause is known and every action is done. The failure reports it covers can close. */
    COMPLETED,
    /** Opened by mistake; only manual investigations can be cancelled. */
    CANCELLED;

    /** Still to be done: keeps the failure reports it covers from closing. */
    public boolean isActive() {
        return this == OPEN || this == IN_PROGRESS;
    }
}
