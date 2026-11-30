package com.workix.workorder;

/** Why work on an order is paused (FR-04). A shortage of parts is a hold, never a lower priority (FR-07). */
public enum HoldReason {

    WAITING_FOR_PARTS("Waiting for parts"),
    WAITING_FOR_PRODUCTION_WINDOW("Waiting for a production window"),
    WAITING_FOR_ACCESS("Waiting for access"),
    /** Needs a note that says why. */
    OTHER("Other");

    private final String label;

    HoldReason(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
