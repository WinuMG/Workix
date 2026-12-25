package com.workix.analytics;

import com.workix.shared.error.ErrorCode;

/** Error codes of the analytics module. */
public enum AnalyticsErrorCode implements ErrorCode {

    /** 422: the period ends before it starts, or is longer than five years. */
    INVALID_PERIOD
}
