package com.workix.recommendation.internal.service;

import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;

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
    List<Work> startWork(UUID subjectId, UUID acceptedBy);

    /** Whether accepting is only an acknowledgement, without work to follow. */
    default boolean acknowledgedOnly() {
        return false;
    }
}
