package com.workix.inventory.internal.domain;

/** How a purchase request came about. */
public enum PurchaseOrigin {

    /** Someone wrote it. */
    MANUAL,
    /** Accepting a recommendation about a low critical spare drafted it (US-13.3). */
    RECOMMENDATION
}
