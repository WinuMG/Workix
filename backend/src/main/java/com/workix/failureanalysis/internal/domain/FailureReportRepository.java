package com.workix.failureanalysis.internal.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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
}
