package com.workix.recommendation.internal.domain;

import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecommendationRepository extends JpaRepository<Recommendation, UUID>,
        JpaSpecificationExecutor<Recommendation> {

    /** Loads the recommendation and locks its row until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Recommendation r where r.id = :id")
    Optional<Recommendation> findLockedById(@Param("id") UUID id);

    /** The latest recommendation of the rule about the subject, open or not. */
    Optional<Recommendation> findFirstByRuleAndSubjectIdOrderByNumberDesc(RecommendationRule rule, UUID subjectId);

    /** Subjects the rule must look at again although it may no longer find anything: open or rejected ones. */
    @Query("""
            select distinct r.subjectId from Recommendation r
            where r.rule = :rule and (r.status in :open or (r.conditionClearedAt is null
              and r.status = com.workix.recommendation.RecommendationStatus.REJECTED))""")
    List<UUID> findSubjectsToFollow(@Param("rule") RecommendationRule rule,
            @Param("open") Collection<RecommendationStatus> open);

    @Query("select r.id from Recommendation r where r.status = :status order by r.number")
    List<UUID> findIdsByStatus(@Param("status") RecommendationStatus status);

    /** Completed before this moment, and their effect was not measured yet (US-13.4). */
    @Query("""
            select r.id from Recommendation r
            where r.status = com.workix.recommendation.RecommendationStatus.COMPLETED and r.closedAt < :before
              and not exists (select v.id from RecommendationReview v where v.recommendationId = r.id)
            order by r.closedAt, r.id""")
    List<UUID> findIdsToMeasure(@Param("before") Instant before);

    /** Recommendations waiting for this work order or investigation. */
    @Query("""
            select distinct a.recommendation.id from RecommendationAction a
            where a.type = :type and a.targetId = :targetId
              and a.status = com.workix.recommendation.internal.domain.ActionStatus.OPEN""")
    List<UUID> findIdsWaitingFor(@Param("type") ActionType type, @Param("targetId") UUID targetId);

    /** The organization's highest recommendation number, 0 when it has none. */
    @Query("select coalesce(max(r.number), 0) from Recommendation r")
    long findHighestNumber();

    /**
     * Holds a PostgreSQL advisory lock on {@code key} until the transaction ends. Reads no table, so it needs no
     * organization filter.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) as held",
            nativeQuery = true)
    long lockUntilCommit(@Param("key") String key);
}
