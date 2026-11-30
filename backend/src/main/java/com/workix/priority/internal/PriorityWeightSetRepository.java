package com.workix.priority.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

interface PriorityWeightSetRepository extends JpaRepository<PriorityWeightSet, UUID> {

    Optional<PriorityWeightSet> findByCriticalityAndSeverityAndImpactAndSafetyAndUrgency(BigDecimal criticality,
            BigDecimal severity, BigDecimal impact, BigDecimal safety, BigDecimal urgency);

    /**
     * Holds a PostgreSQL advisory lock on {@code key} until the transaction ends. Reads no table, so it needs no
     * organization filter.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) as held",
            nativeQuery = true)
    long lockUntilCommit(@Param("key") String key);
}
