package com.workix.recommendation.internal.domain;

/** Whether the work a recommendation led to is finished. */
public enum ActionStatus {
    OPEN,
    DONE,
    /** Withdrawn without a result. */
    CANCELLED
}
