package com.workix.recommendation.internal.service;

import com.workix.recommendation.RecommendationGenerated;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.RecommendationStatusChanged;
import com.workix.recommendation.internal.domain.Recommendation;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Announces what happens to a recommendation. Call it in the transaction of the change, after it was saved. */
@Component
class RecommendationEvents {

    private final ApplicationEventPublisher events;

    RecommendationEvents(ApplicationEventPublisher events) {
        this.events = events;
    }

    void generated(Recommendation recommendation) {
        events.publishEvent(new RecommendationGenerated(UUID.randomUUID(), recommendation.getOrganizationId(),
                recommendation.getId(), recommendation.getNumber(), recommendation.getRule(),
                recommendation.getSubjectType(), recommendation.getSubjectId(), recommendation.getPriority(),
                recommendation.getSummary()));
    }

    /** @param by empty when the application changed it */
    void statusChanged(Recommendation recommendation, RecommendationStatus previous, UUID by, String reason) {
        statusChanged(recommendation, previous, recommendation.getStatus(), by, reason);
    }

    void statusChanged(Recommendation recommendation, RecommendationStatus previous, RecommendationStatus current,
            UUID by, String reason) {
        events.publishEvent(new RecommendationStatusChanged(UUID.randomUUID(), recommendation.getOrganizationId(),
                recommendation.getId(), recommendation.getNumber(), recommendation.getRule(), previous, current, by,
                reason));
    }
}
