package com.workix.priority;

import com.workix.shared.error.ErrorCode;

/**
 * Error codes of the priority engine.
 */
public enum PriorityErrorCode implements ErrorCode {

    /**
     * 422: the work order's priority was never calculated (it was set by hand), so there is nothing to override;
     * change it in the work order's plan instead.
     */
    PRIORITY_NOT_CALCULATED,
    /** 422: an override cannot go below the minimum the safety rating forces (R = 4 High, R = 5 Critical). */
    OVERRIDE_BELOW_SAFETY_MINIMUM,
    /** 422: the work order's priority is not overridden, so there is no override to remove. */
    PRIORITY_NOT_OVERRIDDEN
}
