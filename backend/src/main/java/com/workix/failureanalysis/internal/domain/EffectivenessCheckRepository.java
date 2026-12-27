package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.FailureCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface EffectivenessCheckRepository extends JpaRepository<EffectivenessCheck, UUID> {

    boolean existsByInvestigationIdAndRound(UUID investigationId, int round);

    /** The results so far, latest first. */
    List<EffectivenessCheck> findByInvestigationIdOrderByRoundDesc(UUID investigationId);

    /**
     * Completed investigations whose latest completion was before {@code before} and has no result yet. Those without a
     * kind of failure have no similar one to look for: the review of their recommendation compares figures (US-13.4).
     */
    @Query("""
            select i.id as id, i.number as number, i.equipmentId as equipmentId, i.category as category
            from Investigation i
            where i.status = com.workix.failureanalysis.InvestigationStatus.COMPLETED and i.completedAt < :before
              and i.category is not null
              and not exists (select c.id from EffectivenessCheck c
                              where c.investigationId = i.id and c.round = i.reopenedCount)
            order by i.completedAt, i.id""")
    List<Due> findDue(@Param("before") Instant before);

    /** An investigation to check; its kind of failure never changes, so it can be locked before it is loaded. */
    interface Due {

        UUID getId();

        long getNumber();

        UUID getEquipmentId();

        FailureCategory getCategory();
    }
}
