package com.workix.recommendation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Where a recommendation is in its lifecycle (FR-10, figure 2). */
public enum RecommendationStatus {

    /** Found by a rule, waiting for a decision. */
    PENDING_REVIEW,
    /** A good idea, but nothing to follow yet: a stock recommendation that was acknowledged. */
    ACCEPTED,
    /** Accepted, and the work order or investigation it led to is being worked on. */
    IN_PROGRESS,
    /** The work is finished. After 90 days its effect is measured (US-13.4). */
    COMPLETED,
    /** Not followed, with a reason. Final. */
    REJECTED,
    /** The problem was gone before anyone decided, or the work was cancelled. Final. */
    EXPIRED,
    /** A manager confirmed whether it helped. Final. */
    EFFECTIVENESS_REVIEWED;

    /** Not final: at most one recommendation per rule and subject has one of these. */
    public static final Set<RecommendationStatus> OPEN =
            Collections.unmodifiableSet(EnumSet.of(PENDING_REVIEW, ACCEPTED, IN_PROGRESS));

    public boolean isOpen() {
        return OPEN.contains(this);
    }
}
