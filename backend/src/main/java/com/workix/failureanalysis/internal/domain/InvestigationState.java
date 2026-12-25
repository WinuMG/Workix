package com.workix.failureanalysis.internal.domain;

/** Whether a failure report needs an investigation before it can close (FR-05). */
public enum InvestigationState {

    /** The failure was not serious enough to need one. */
    NOT_REQUIRED,

    /** Required and not complete yet: the report cannot close. */
    OPEN,

    COMPLETE
}
