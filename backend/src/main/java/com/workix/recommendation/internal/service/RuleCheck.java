package com.workix.recommendation.internal.service;

import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import com.workix.recommendation.internal.domain.ReviewPeriods;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One rule of FR-10. The {@link RecommendationEngine} finds the implementations and does the rest: one recommendation
 * per subject, updating, expiring. Runs inside the organization's scope.
 */
interface RuleCheck {

    RecommendationRule rule();

    /** Every subject the rule may find something about now; {@link #check} decides. */
    Collection<UUID> candidates();

    /** What the rule finds about this equipment or part now; empty when there is no problem. */
    Optional<Finding> check(UUID subjectId);

    /**
     * Someone accepted the recommendation: starts its work, or finds the work that is already being done. Runs in the
     * transaction of the acceptance.
     *
     * @return the work, empty when nothing is left to do
     */
    List<Work> startWork(UUID subjectId, Acceptance acceptance);

    /** Which recommendation was accepted, and by whom. */
    record Acceptance(UUID recommendationId, UUID by) {
    }

    /**
     * Until when the rule stays quiet after its recommendation was completed: figures that look back still contain the
     * time before the work was done, and would raise the same problem again the next night.
     *
     * @return the first day it may speak up again; by default the day of the completion
     */
    default LocalDate quietUntil(LocalDate completedOn) {
        return completedOn;
    }

    /** The measure of the rule before the recommendation was found and after it was completed (US-13.4). */
    Comparison compare(UUID subjectId, ReviewPeriods periods);

    /** Whether accepting can be only an acknowledgement, without work to follow. */
    default boolean acknowledgedOnly() {
        return false;
    }
}
