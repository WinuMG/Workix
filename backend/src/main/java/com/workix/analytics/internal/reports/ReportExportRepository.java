package com.workix.analytics.internal.reports;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The current organization's report exports. */
interface ReportExportRepository extends JpaRepository<ReportExport, UUID> {

    String LOCK_TIMEOUT = "jakarta.persistence.lock.timeout";

    /** What Hibernate turns into {@code FOR UPDATE SKIP LOCKED}. */
    String SKIP_LOCKED = "-2";

    @Query("select e from ReportExport e where e.requestedBy = :userId order by e.requestedAt desc, e.id desc")
    Page<ReportExport> findOwn(@Param("userId") UUID userId, Pageable pageable);

    Optional<ReportExport> findByIdAndRequestedBy(UUID id, UUID requestedBy);

    @Query("select count(e) from ReportExport e where e.requestedBy = :userId and e.status = PENDING")
    long countPending(@Param("userId") UUID userId);

    /**
     * Takes an export that is still to be made and keeps others off it until the transaction ends. Empty when it is
     * finished, or being made at this moment.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = LOCK_TIMEOUT, value = SKIP_LOCKED))
    @Query("select e from ReportExport e where e.id = :id and e.status = PENDING")
    Optional<ReportExport> takePending(@Param("id") UUID id);

    /** Exports requested before {@code moment} that are not finished and that nobody is making. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = LOCK_TIMEOUT, value = SKIP_LOCKED))
    @Query("select e from ReportExport e where e.status = PENDING and e.requestedAt < :moment")
    List<ReportExport> takeAbandoned(@Param("moment") Instant moment);

    /** The files go with them. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ReportExport e where e.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
