package com.workix.inventory.internal.domain;

/** What changed the quantity on hand. */
public enum StockMovementType {

    /** Stock delivered into the store. */
    RECEIPT,
    /** A correction after a count, damage or loss. */
    ADJUSTMENT,
    /** Taken out for a work order. */
    ISSUE,
    /** Given back from a work order. */
    RETURN
}
