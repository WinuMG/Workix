package com.workix.analytics;

import com.workix.shared.error.ErrorCode;

/** Error codes of the analytics module. */
public enum AnalyticsErrorCode implements ErrorCode {

    /** 422: the period ends before it starts, or is longer than five years. */
    INVALID_PERIOD,
    /** 422: this report cannot be limited to what was chosen, for example stock movements to a department. */
    REPORT_FILTER_NOT_SUPPORTED,
    /** 422: too many rows to wait for; request the export in the background instead. */
    REPORT_TOO_LARGE,
    /** 422: the user is still waiting for as many exports as they may have at a time. */
    TOO_MANY_EXPORTS,
    /** 422: the file of an export is not ready, or could not be made. */
    EXPORT_NOT_READY
}
