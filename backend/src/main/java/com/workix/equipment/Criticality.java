package com.workix.equipment;

/**
 * How important a piece of equipment is to production and safety (FR-02). The priority engine turns it into the
 * equipment criticality rating C (FR-07): Low = 1, Medium = 3, High = 4, Critical = 5.
 */
public enum Criticality {

    LOW(1),
    MEDIUM(3),
    HIGH(4),
    CRITICAL(5);

    private final int priorityRating;

    Criticality(int priorityRating) {
        this.priorityRating = priorityRating;
    }

    /** The rating C of the priority formula (FR-07). */
    public int priorityRating() {
        return priorityRating;
    }
}
