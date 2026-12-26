package com.workix.workorder.internal.domain;

import com.workix.workorder.WorkOrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkOrderRepository extends JpaRepository<WorkOrder, UUID>, JpaSpecificationExecutor<WorkOrder> {

    Optional<WorkOrder> findByFailureReportId(UUID failureReportId);

    /**
     * Loads the order and locks its row until the transaction ends ({@code SELECT ... FOR UPDATE}), so changes that
     * carry no version (labor, notes, calculated priority) run one after the other and see each other's result.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WorkOrder w where w.id = :id")
    Optional<WorkOrder> findLockedById(@Param("id") UUID id);

    /**
     * Loads the order and holds a share lock on its row until the transaction ends ({@code SELECT ... FOR SHARE}):
     * status changes, which lock the row, wait until then; other share lockers do not.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select w from WorkOrder w where w.id = :id")
    Optional<WorkOrder> findSharedById(@Param("id") UUID id);

    long countByEquipmentId(UUID equipmentId);

    /** The equipment's latest orders by when work started, or by creation while it has not (US-04.2). */
    @Query("select w from WorkOrder w where w.equipmentId = :equipmentId "
            + "order by coalesce(w.startedAt, w.createdAt) desc, w.id desc")
    List<WorkOrder> findNewestOfEquipment(@Param("equipmentId") UUID equipmentId, Limit limit);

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

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select count(w) from WorkOrder w where coalesce(w.startedAt, w.createdAt) >= :from and coalesce(w.startedAt, w.createdAt) < :to
              and (:anyEquipment = true or w.equipmentId = :equipmentId)""")
    long countBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select w from WorkOrder w where coalesce(w.startedAt, w.createdAt) >= :from and coalesce(w.startedAt, w.createdAt) < :to
              and (:anyEquipment = true or w.equipmentId = :equipmentId)""")
    List<WorkOrder> findBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);
}
