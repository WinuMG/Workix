package com.workix.failureanalysis.internal.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FailureReportRepository extends JpaRepository<FailureReport, UUID> {

    /** The report a corrective work order was created for. */
    Optional<FailureReport> findByWorkOrderId(UUID workOrderId);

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
}
