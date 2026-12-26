package com.workix.failureanalysis.internal.domain;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The queries behind {@link com.workix.failureanalysis.DowntimeHistory}, over whole reporting periods. */
public interface DowntimeHistoryRepository extends Repository<DowntimeEvent, UUID> {

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select d from DowntimeEvent d
            where d.startedAt < :to and (d.endedAt is null or d.endedAt > :from)
              and (:anyEquipment = true or d.equipmentId = :equipmentId)
            order by d.startedAt, d.id""")
    List<DowntimeEvent> findOverlapping(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select f.equipmentId as equipmentId, f.failedAt as failedAt from FailureReport f
            where f.equipmentStopped = true and f.failedAt >= :from and f.failedAt < :to
              and (:anyEquipment = true or f.equipmentId = :equipmentId)
            order by f.failedAt, f.id""")
    List<FailureRow> findFailures(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);

    interface FailureRow {

        UUID getEquipmentId();

        Instant getFailedAt();
    }
}
