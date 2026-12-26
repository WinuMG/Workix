package com.workix.failureanalysis.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import com.workix.failureanalysis.CapaActionStatus;
import com.workix.failureanalysis.CapaActionType;
import com.workix.failureanalysis.InvestigationStatus;

public interface CapaActionRepository extends JpaRepository<CapaAction, UUID>, JpaSpecificationExecutor<CapaAction> {

    List<CapaAction> findByInvestigationIdOrderByCreatedAtAsc(UUID investigationId);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select count(a) from CapaAction a join Investigation i on i.id = a.investigationId
            where a.dueDate between :dueFrom and :dueTo and a.status in :statuses
              and (:anyEquipment = true or i.equipmentId = :equipmentId)""")
    long countForReport(@Param("dueFrom") LocalDate dueFrom, @Param("dueTo") LocalDate dueTo,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId,
            @Param("statuses") Collection<CapaActionStatus> statuses);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select a.id as id, i.number as investigationNumber, i.status as investigationStatus,
                   i.equipmentId as equipmentId, a.type as type, a.description as description, a.ownerId as ownerId,
                   a.dueDate as dueDate, a.status as status, a.startedAt as startedAt, a.doneAt as doneAt,
                   a.verifiedAt as verifiedAt, a.ineffectiveCount as ineffectiveCount
            from CapaAction a join Investigation i on i.id = a.investigationId
            where a.dueDate between :dueFrom and :dueTo and a.status in :statuses
              and (:anyEquipment = true or i.equipmentId = :equipmentId)
            order by a.dueDate, i.number, a.createdAt, a.id""")
    List<CapaRow> findForReport(@Param("dueFrom") LocalDate dueFrom, @Param("dueTo") LocalDate dueTo,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId,
            @Param("statuses") Collection<CapaActionStatus> statuses);

    interface CapaRow {

        UUID getId();

        long getInvestigationNumber();

        InvestigationStatus getInvestigationStatus();

        UUID getEquipmentId();

        CapaActionType getType();

        String getDescription();

        UUID getOwnerId();

        LocalDate getDueDate();

        CapaActionStatus getStatus();

        Instant getStartedAt();

        Instant getDoneAt();

        Instant getVerifiedAt();

        int getIneffectiveCount();
    }
}
