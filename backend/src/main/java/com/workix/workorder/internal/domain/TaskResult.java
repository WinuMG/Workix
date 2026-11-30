package com.workix.workorder.internal.domain;

/** The result of one checklist task, recorded while the work is done (FR-04). */
public enum TaskResult {

    DONE,
    /** Needs a note that says why. */
    NOT_DONE,
    NOT_APPLICABLE
}
