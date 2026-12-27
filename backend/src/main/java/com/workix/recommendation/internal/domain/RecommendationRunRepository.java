package com.workix.recommendation.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface RecommendationRunRepository extends JpaRepository<RecommendationRun, UUID> {

    boolean existsByRunOn(LocalDate runOn);

    Optional<RecommendationRun> findFirstByOrderByRunOnDesc();
}
