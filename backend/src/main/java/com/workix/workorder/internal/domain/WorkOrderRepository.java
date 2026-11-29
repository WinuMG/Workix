package com.workix.workorder.internal.domain;

import com.workix.workorder.WorkOrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface WorkOrderRepository extends JpaRepository<WorkOrder, UUID>, JpaSpecificationExecutor<WorkOrder> {

    Optional<WorkOrder> findByFailureReportId(UUID failureReportId);

    Optional<WorkOrder> findFirstByScheduleIdAndStatusIn(UUID scheduleId, Collection<WorkOrderStatus> statuses);

    /** The organization's highest work order number, 0 when it has none. */
    @Query("select coalesce(max(w.number), 0) from WorkOrder w")
    long findHighestNumber();

    /**
     * Holds a PostgreSQL advisory lock on {@code key} until the transaction ends. Reads no table, so it needs no
     * organization filter.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) as held",
            nativeQuery = true)
    long lockUntilCommit(@Param("key") String key);
}
