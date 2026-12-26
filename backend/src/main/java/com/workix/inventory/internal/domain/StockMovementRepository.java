package com.workix.inventory.internal.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface StockMovementRepository extends JpaRepository<StockMovement, UUID> {

    Page<StockMovement> findByPartId(UUID partId, Pageable pageable);

    /** @param partId ignored when {@code anyPart}, but never {@code null} */
    @Query("""
            select count(m) from StockMovement m where m.createdAt >= :from and m.createdAt < :to
              and (:anyPart = true or m.partId = :partId)""")
    long countBetween(@Param("from") Instant from, @Param("to") Instant to, @Param("anyPart") boolean anyPart,
            @Param("partId") UUID partId);

    /**
     * Oldest first, with the names of the parts.
     *
     * @param partId ignored when {@code anyPart}, but never {@code null}
     */
    @Query("""
            select m.id as id, m.createdAt as createdAt, p.partNumber as partNumber, p.name as partName,
                   p.unit as unit, m.type as type, m.quantity as quantity, m.unitCost as unitCost,
                   m.quantityAfter as quantityAfter, m.adjustmentReason as adjustmentReason,
                   m.reference as reference, m.notes as notes, m.workOrderId as workOrderId,
                   m.performedBy as performedBy
            from StockMovement m join SparePart p on p.id = m.partId
            where m.createdAt >= :from and m.createdAt < :to and (:anyPart = true or m.partId = :partId)
            order by m.createdAt, m.id""")
    List<MovementRow> findBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyPart") boolean anyPart, @Param("partId") UUID partId);

    interface MovementRow {

        UUID getId();

        Instant getCreatedAt();

        String getPartNumber();

        String getPartName();

        String getUnit();

        StockMovementType getType();

        BigDecimal getQuantity();

        BigDecimal getUnitCost();

        BigDecimal getQuantityAfter();

        AdjustmentReason getAdjustmentReason();

        String getReference();

        String getNotes();

        UUID getWorkOrderId();

        UUID getPerformedBy();
    }
}
