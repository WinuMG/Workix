package com.workix.recommendation.internal.service;

import com.workix.organization.OrganizationSettingsLookup;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Recommendation;
import com.workix.recommendation.internal.domain.RecommendationRepository;
import com.workix.recommendation.internal.domain.RecommendationReview;
import com.workix.recommendation.internal.domain.RecommendationReviewRepository;
import com.workix.recommendation.internal.domain.ReviewPeriods;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Measures whether completed recommendations helped (US-13.4, sub-task 13.4.1): once the 90 days after the completion
 * are over, the measure of the rule in those days is compared with the 90 days before it was found. Each
 * recommendation is measured once; a manager confirms the result.
 */
@Service
class EffectivenessReviews {

    private static final Logger log = LoggerFactory.getLogger(EffectivenessReviews.class);

    private final RecommendationRepository recommendations;
    private final RecommendationReviewRepository reviews;
    private final RecommendationEngine engine;
    private final OrganizationSettingsLookup settings;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final int days;
    private final int noChangePercent;

    /**
     * @param days            how long the periods before and after are (FR-10)
     * @param noChangePercent a smaller difference than this is suggested as no change
     */
    EffectivenessReviews(RecommendationRepository recommendations, RecommendationReviewRepository reviews,
            RecommendationEngine engine, OrganizationSettingsLookup settings,
            PlatformTransactionManager transactionManager, Clock clock,
            @Value("${workix.recommendation.effectiveness.days:90}") int days,
            @Value("${workix.recommendation.effectiveness.no-change-percent:10}") int noChangePercent) {
        this.recommendations = recommendations;
        this.reviews = reviews;
        this.engine = engine;
        this.settings = settings;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.days = days;
        this.noChangePercent = noChangePercent;
    }

    /**
     * Measures every recommendation of the organization whose 90 days are over. Each has its own transaction; one that
     * fails is logged and tried again on the next run.
     *
     * @return how many were measured
     */
    int measureDue() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), settings.timeZone());
        Instant completedBefore = today.minusDays(days).atStartOfDay(settings.timeZone()).toInstant();
        int measured = 0;
        for (UUID id : recommendations.findIdsToMeasure(completedBefore)) {
            try {
                if (Boolean.TRUE.equals(transactions.execute(status -> measure(id)))) {
                    measured++;
                }
            } catch (RuntimeException e) {
                log.error("The effect of recommendation {} could not be measured; it is tried again.", id, e);
            }
        }
        return measured;
    }

    private boolean measure(UUID id) {
        Recommendation recommendation = recommendations.findLockedById(id).orElseThrow();
        if (recommendation.getStatus() != RecommendationStatus.COMPLETED || reviews.existsByRecommendationId(id)) {
            return false;
        }
        ReviewPeriods periods = ReviewPeriods.of(dayOf(recommendation.getGeneratedAt()),
                dayOf(recommendation.getClosedAt()), days);
        Comparison comparison = engine.check(recommendation.getRule())
                .compare(recommendation.getSubjectId(), periods);
        reviews.saveAndFlush(new RecommendationReview(id, periods, comparison, noChangePercent));
        return true;
    }

    /** The day a completed recommendation is measured: the first one after its period. */
    LocalDate dueOn(Recommendation recommendation) {
        return dayOf(recommendation.getClosedAt()).plusDays(days + 1L);
    }

    private LocalDate dayOf(Instant moment) {
        return LocalDate.ofInstant(moment, settings.timeZone());
    }
}
