package com.workix.workorder;

/**
 * The priority class of a work order (FR-07), lowest first. The priority engine calculates it from a score (US-07.1);
 * until it has, the class chosen when the order was created applies.
 */
public enum WorkOrderPriority {

    LOW(1),
    MEDIUM(2),
    HIGH(3),
    CRITICAL(4);

    private final int rank;

    WorkOrderPriority(int rank) {
        this.rank = rank;
    }

    /** 1 (Low) to 4 (Critical); the work order list sorts by it, highest first. */
    public int rank() {
        return rank;
    }
}
