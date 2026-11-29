package com.workix.workorder.internal.domain;

/**
 * What happened to a work order, as kept in its status history. US-05.1 writes CREATED, ASSIGNED and REASSIGNED;
 * the other actions belong to the execute, verify and cancel steps (US-05.2, US-05.3).
 */
public enum HistoryAction {

    CREATED,
    /** First lead technician set: OPEN to ASSIGNED. */
    ASSIGNED,
    /** Lead technician or helpers changed; the status stays the same. */
    REASSIGNED,
    STARTED,
    HELD,
    RESUMED,
    COMPLETED,
    VERIFIED,
    REJECTED,
    CANCELLED
}
