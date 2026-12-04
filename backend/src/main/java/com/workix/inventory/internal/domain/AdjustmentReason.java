package com.workix.inventory.internal.domain;

/** Why stock was adjusted. */
public enum AdjustmentReason {

    /** A stock count found a different quantity. */
    COUNT_CORRECTION,
    DAMAGED,
    EXPIRED,
    LOST,
    /** Stock turned up that was not on record. */
    FOUND,
    /** Needs a note saying what happened. */
    OTHER
}
