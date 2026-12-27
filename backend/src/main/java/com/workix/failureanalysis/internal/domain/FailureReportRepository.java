package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.FailureCategory;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FailureReportRepository extends JpaRepository<FailureReport, UUID>,
        JpaSpecificationExecutor<FailureReport> {

    /**
     * Loads the report of a corrective work order and locks its row until the transaction ends, so work order changes
     * that arrive at the same moment update the status one after the other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FailureReport f where f.workOrderId = :workOrderId")
    Optional<FailureReport> findLockedByWorkOrderId(@Param("workOrderId") UUID workOrderId);

    /** The report a corrective work order was created for. */
    Optional<FailureReport> findByWorkOrderId(UUID workOrderId);

    /** Loads the report and locks its row until the transaction ends, like {@link #findLockedByWorkOrderId}. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FailureReport f where f.id = :id")
    Optional<FailureReport> findLockedById(@Param("id") UUID id);

    /**
     * The failures of this kind on this equipment that happened since {@code since} (US-10.1), oldest first: the
     * reports a repeat failure is counted from.
     */
    @Query("""
            select f.id from FailureReport f
            where f.equipmentId = :equipmentId and f.category = :category and f.failedAt >= :since
            order by f.failedAt, f.id""")
    List<UUID> findSimilarSince(@Param("equipmentId") UUID equipmentId,
            @Param("category") FailureCategory category, @Param("since") Instant since);

    /** The kinds of failure that happened at least {@code times} times on the same equipment since {@code since}. */
    @Query("""
            select f.equipmentId as equipmentId, f.category as category from FailureReport f
            where f.failedAt >= :since group by f.equipmentId, f.category having count(f) >= :times
            order by f.equipmentId, f.category""")
    List<FailureKind> findKindsRepeatedSince(@Param("since") Instant since, @Param("times") long times);

    interface FailureKind {

        UUID getEquipmentId();

        FailureCategory getCategory();
    }

    /** The failures of this kind on this equipment between the two moments (both exclusive), oldest first (US-10.6). */
    @Query("""
            select f from FailureReport f
            where f.equipmentId = :equipmentId and f.category = :category
              and f.failedAt > :after and f.failedAt < :before
            order by f.failedAt, f.id""")
    List<FailureReport> findSimilarBetween(@Param("equipmentId") UUID equipmentId,
            @Param("category") FailureCategory category, @Param("after") Instant after,
            @Param("before") Instant before);

    /** The organization's highest failure report number, 0 when it has none. */
    @Query("select coalesce(max(f.number), 0) from FailureReport f")
    long findHighestNumber();

    /**
     * Holds a PostgreSQL advisory lock on {@code key} until the transaction ends. Reads no table, so it needs no
     * organization filter.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) as held",
            nativeQuery = true)
    long lockUntilCommit(@Param("key") String key);

    long countByEquipmentId(UUID equipmentId);

    /** The equipment's latest records, newest first (US-04.2). */
    List<FailureReport> findByEquipmentIdOrderByFailedAtDescIdDesc(UUID equipmentId, Limit limit);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select count(f) from FailureReport f where f.failedAt >= :from and f.failedAt < :to
              and (:anyEquipment = true or f.equipmentId = :equipmentId)""")
    long countBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select f from FailureReport f where f.failedAt >= :from and f.failedAt < :to
              and (:anyEquipment = true or f.equipmentId = :equipmentId)""")
    List<FailureReport> findBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);
}
