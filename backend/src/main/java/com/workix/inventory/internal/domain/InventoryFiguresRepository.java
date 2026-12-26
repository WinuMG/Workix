package com.workix.inventory.internal.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** The queries behind {@link com.workix.inventory.InventoryFigures}. */
public interface InventoryFiguresRepository extends Repository<SparePart, UUID> {

    @Query("""
            select l.workOrderId as workOrderId, sum(l.issuedCost) as cost from WorkOrderPart l
            where l.workOrderId in :workOrderIds group by l.workOrderId""")
    List<OrderCost> sumIssuedCost(@Param("workOrderIds") Collection<UUID> workOrderIds);

    /** Low as in {@link SparePart#isLowStock()}; the largest shortage first. */
    @Query("""
            select p from SparePart p
            where p.active = true and p.quantityOnHand - p.quantityReserved <= p.minimumStock
            order by p.quantityOnHand - p.quantityReserved - p.minimumStock, p.partNumber""")
    List<SparePart> findLowest(Limit limit);

    interface OrderCost {

        UUID getWorkOrderId();

        BigDecimal getCost();
    }
}
