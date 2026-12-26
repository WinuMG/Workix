package com.workix.notification.internal.domain;

/** What kind of record a notification opens. */
public enum NotificationTarget {
    WORK_ORDER,
    SPARE_PART,
    /** The list of report files. */
    REPORT_EXPORT
}
