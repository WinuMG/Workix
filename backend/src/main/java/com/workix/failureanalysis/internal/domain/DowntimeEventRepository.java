package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.DowntimeRecords.DowntimeRecord;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DowntimeEventRepository extends JpaRepository<DowntimeEvent, UUID>,
        JpaSpecificationExecutor<DowntimeEvent> {

    boolean existsBySourceEventId(UUID sourceEventId);

    /** The open downtime linked to a work order (at most one: an order is about one piece of equipment). */
    @Query("select d from DowntimeEvent d where d.workOrderId = :workOrderId and d.endedAt is null")
    List<DowntimeEvent> findOpenByWorkOrderId(@Param("workOrderId") UUID workOrderId);

    long countByEquipmentId(UUID equipmentId);

    /** The equipment's latest records, newest first (US-04.2). */
    List<DowntimeEvent> findByEquipmentIdOrderByStartedAtDescIdDesc(UUID equipmentId, Limit limit);

    /**
     * Downtime overlapping {@code [from, to)} with the category of its breakdown report, for analytics. Reads only the
     * needed columns, because a period can hold thousands of events.
     */
    @Query("""
            select new com.workix.failureanalysis.DowntimeRecords$DowntimeRecord(
                d.id, d.equipmentId, d.startedAt, d.endedAt, d.reason, f.category)
            from DowntimeEvent d left join FailureReport f on f.id = d.failureReportId
            where d.startedAt < :to and (d.endedAt is null or d.endedAt > :from)""")
    List<DowntimeRecord> findRecordsOverlapping(@Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select new com.workix.failureanalysis.DowntimeRecords$DowntimeRecord(
                d.id, d.equipmentId, d.startedAt, d.endedAt, d.reason, f.category)
            from DowntimeEvent d left join FailureReport f on f.id = d.failureReportId
            where d.startedAt < :to and (d.endedAt is null or d.endedAt > :from) and d.equipmentId = :equipmentId""")
    List<DowntimeRecord> findRecordsOverlapping(@Param("from") Instant from, @Param("to") Instant to,
            @Param("equipmentId") UUID equipmentId);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select count(d) from DowntimeEvent d where d.startedAt >= :from and d.startedAt < :to
              and (:anyEquipment = true or d.equipmentId = :equipmentId)""")
    long countBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select d from DowntimeEvent d where d.startedAt >= :from and d.startedAt < :to
              and (:anyEquipment = true or d.equipmentId = :equipmentId)""")
    List<DowntimeEvent> findBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);
}
