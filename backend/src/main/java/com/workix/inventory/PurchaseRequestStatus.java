package com.workix.inventory;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Where a purchase request stands (FR-08): DRAFT, SUBMITTED, APPROVED or REJECTED, ORDERED, PARTIALLY_RECEIVED,
 * RECEIVED, CLOSED. It can be cancelled before it is ordered.
 */
public enum PurchaseRequestStatus {

    DRAFT,
    /** Waits for the decision. */
    SUBMITTED,
    APPROVED,
    REJECTED,
    /** Sent to the supplier; nothing has arrived yet. */
    ORDERED,
    PARTIALLY_RECEIVED,
    RECEIVED,
    CLOSED,
    CANCELLED;

    /** Something may still arrive: what is outstanding counts as on order. */
    public static final Set<PurchaseRequestStatus> ON_ORDER =
            Collections.unmodifiableSet(EnumSet.of(ORDERED, PARTIALLY_RECEIVED));

    /** On its way to more stock, from the draft to the last delivery. */
    public static final Set<PurchaseRequestStatus> OPEN =
            Collections.unmodifiableSet(EnumSet.of(DRAFT, SUBMITTED, APPROVED, ORDERED, PARTIALLY_RECEIVED));

    public boolean isOnOrder() {
        return ON_ORDER.contains(this);
    }

    public boolean isOpen() {
        return OPEN.contains(this);
    }
}
