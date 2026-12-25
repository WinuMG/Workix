package com.workix.inventory.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkOrderPartRepository extends JpaRepository<WorkOrderPart, UUID>,
        JpaSpecificationExecutor<WorkOrderPart> {

    Optional<WorkOrderPart> findByWorkOrderIdAndPartId(UUID workOrderId, UUID partId);

    /**
     * Which order and part a line belongs to, without loading the line: it is loaded once the part is locked, so
     * its quantities are the locked state.
     */
    @Query("select l.workOrderId as workOrderId, l.partId as partId from WorkOrderPart l where l.id = :id")
    Optional<LineKeys> findKeysById(@Param("id") UUID id);

    /** The parts reserved for an order, in id order: locks are always taken in this order, so they cannot deadlock. */
    @Query("select l.partId from WorkOrderPart l where l.workOrderId = :workOrderId and l.quantityReserved > 0 "
            + "order by l.partId")
    List<UUID> findReservedPartIds(@Param("workOrderId") UUID workOrderId);

    List<WorkOrderPart> findByWorkOrderId(UUID workOrderId);

    /** Lines with parts issued that are neither given back nor used up. */
    @Query("select l from WorkOrderPart l where l.workOrderId = :workOrderId "
            + "and l.quantityIssued > l.quantityReturned")
    List<WorkOrderPart> findOutstanding(@Param("workOrderId") UUID workOrderId);

    interface LineKeys {

        UUID getWorkOrderId();

        UUID getPartId();
    }
}
