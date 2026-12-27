package com.workix.recommendation.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecommendationReviewRepository extends JpaRepository<RecommendationReview, UUID> {

    boolean existsByRecommendationId(UUID recommendationId);

    Optional<RecommendationReview> findByRecommendationId(UUID recommendationId);

    List<RecommendationReview> findByRecommendationIdIn(Collection<UUID> recommendationIds);
}
