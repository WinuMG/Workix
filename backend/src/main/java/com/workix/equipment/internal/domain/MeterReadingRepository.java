package com.workix.equipment.internal.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MeterReadingRepository extends JpaRepository<MeterReading, UUID> {

    Page<MeterReading> findByEquipmentId(UUID equipmentId, Pageable pageable);

    Optional<MeterReading> findFirstByEquipmentIdOrderByReadAtDesc(UUID equipmentId);

    /** The newest reading of each. */
    @Query("""
            select r from MeterReading r where r.equipmentId in :equipmentIds and r.readAt =
                (select max(n.readAt) from MeterReading n where n.equipmentId = r.equipmentId)""")
    List<MeterReading> findNewest(@Param("equipmentIds") Collection<UUID> equipmentIds);

    /**
     * The readings between two moments and the nearest one on either side, by equipment and time.
     *
     * @param equipmentId {@code null} for all equipment
     */
    @Query("""
            select r from MeterReading r
            where (:equipmentId is null or r.equipmentId = :equipmentId)
              and r.readAt >= coalesce((select max(b.readAt) from MeterReading b
                                        where b.equipmentId = r.equipmentId and b.readAt <= :from), :from)
              and r.readAt <= coalesce((select min(a.readAt) from MeterReading a
                                        where a.equipmentId = r.equipmentId and a.readAt >= :to), :to)
            order by r.equipmentId, r.readAt""")
    List<MeterReading> findAround(@Param("from") Instant from, @Param("to") Instant to,
            @Param("equipmentId") UUID equipmentId);
}
