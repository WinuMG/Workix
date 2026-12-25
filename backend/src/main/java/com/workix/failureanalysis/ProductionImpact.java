package com.workix.failureanalysis;

/** What a downtime event did to production (US-06.2). */
public enum ProductionImpact {

    /** Nothing was lost, for example the machine was on standby or a spare took over. */
    NONE,
    /** Production went on at a lower rate. */
    REDUCED,
    /** Production stopped. */
    STOPPED;

    /**
     * The impact that a breakdown's production impact rating (FR-07 I, 1 to 5) stands for: 1 none, 2 a minor slowdown
     * and 3 reduced output are a reduction at most, 4 and 5 a stopped line or plant.
     */
    public static ProductionImpact ofRating(int rating) {
        if (rating < 1 || rating > 5) {
            throw new IllegalArgumentException("Ratings are from 1 to 5, was " + rating);
        }
        return rating == 1 ? NONE : rating <= 3 ? REDUCED : STOPPED;
    }
}
