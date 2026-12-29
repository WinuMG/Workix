package com.workix.notification.internal.domain;

/** How far an email is. */
public enum EmailStatus {

    /** Not sent yet, or to be tried again. */
    PENDING,
    /** The mail server took it. */
    SENT,
    /** Given up after the last retry. */
    FAILED,
    /** The recipient was deactivated before it was sent. */
    SKIPPED
}
