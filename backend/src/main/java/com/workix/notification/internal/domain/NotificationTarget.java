package com.workix.notification.internal.domain;

/** What kind of record a notification opens. */
public enum NotificationTarget {

    WORK_ORDER,
    /** A reported breakdown. */
    FAILURE_REPORT,
    INVESTIGATION,
    RECOMMENDATION,
    SPARE_PART,
    PURCHASE_REQUEST,
    /** The list of report files. */
    REPORT_EXPORT
}
