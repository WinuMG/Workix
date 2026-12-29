package com.workix.inventory.internal.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SparePartRepository extends JpaRepository<SparePart, UUID>, JpaSpecificationExecutor<SparePart> {

    boolean existsByPartNumber(String partNumber);

    boolean existsByPartNumberAndIdNot(String partNumber, UUID id);

    /**
     * Loads the part and locks its row until the transaction ends ({@code SELECT ... FOR UPDATE}). Every change to a
     * part goes through here: of two people taking the last item, the second waits for the first and then sees that
     * nothing is left. Call it before loading the part in the transaction, so the state is the locked one.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from SparePart p where p.id = :id")
    Optional<SparePart> findLockedById(@Param("id") UUID id);

    /** The ids of the parts that exist, in the order in which several parts are locked, so nobody waits in a circle. */
    @Query("select p.id from SparePart p where p.id in :ids order by p.id")
    List<UUID> findIdsInLockOrder(@Param("ids") Collection<UUID> ids);

    /** Low as in {@link SparePart#isLowStock()}, the largest shortage first. */
    @Query("""
            select p from SparePart p
            where p.active = true and p.quantityOnHand - p.quantityReserved <= p.minimumStock
            order by p.critical desc, p.quantityOnHand - p.quantityReserved - p.minimumStock, p.partNumber""")
    List<SparePart> findLowStock(Limit limit);

    /** Critical spares of which less than the minimum is available, as {@link SparePart#isCriticallyShort()}. */
    @Query("""
            select p from SparePart p
            where p.active = true and p.critical = true
              and p.quantityOnHand - p.quantityReserved < p.minimumStock
            order by p.partNumber""")
    List<SparePart> findCriticallyShort();

    /** The numbers behind the inventory tiles, in one pass. */
    @Query("""
            select count(p) as activeParts,
                   coalesce(sum(case when p.quantityOnHand - p.quantityReserved <= p.minimumStock then 1 else 0 end), 0)
                       as lowStock,
                   coalesce(sum(case when p.quantityOnHand - p.quantityReserved <= 0 then 1 else 0 end), 0)
                       as outOfStock,
                   coalesce(sum(p.quantityOnHand * p.averageUnitCost), 0) as stockValue
            from SparePart p where p.active = true""")
    StockSummary summarize();

    interface StockSummary {

        long getActiveParts();

        long getLowStock();

        long getOutOfStock();

        BigDecimal getStockValue();
    }
}
