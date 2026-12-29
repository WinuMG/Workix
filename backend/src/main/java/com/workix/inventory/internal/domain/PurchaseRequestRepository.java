package com.workix.inventory.internal.domain;

import com.workix.inventory.PurchaseRequestStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PurchaseRequestRepository extends JpaRepository<PurchaseRequest, UUID>,
        JpaSpecificationExecutor<PurchaseRequest> {

    /** The organization's highest purchase request number, 0 when it has none. */
    @Query("select coalesce(max(r.number), 0) from PurchaseRequest r")
    long findHighestNumber();

    /**
     * Holds a PostgreSQL advisory lock on {@code key} until the transaction ends. Reads no table, so it needs no
     * organization filter.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) as held",
            nativeQuery = true)
    long lockUntilCommit(@Param("key") String key);

    /** How much of each part is ordered and not here yet; parts of which nothing is on order are left out. */
    @Query("""
            select l.partId as partId, sum(l.quantity - l.quantityReceived) as quantity
            from PurchaseRequestLine l
            where l.partId in :partIds and l.purchaseRequest.status in :statuses
            group by l.partId""")
    List<PartQuantity> sumOutstanding(@Param("partIds") Collection<UUID> partIds,
            @Param("statuses") Collection<PurchaseRequestStatus> statuses);

    /** Requests in one of the statuses that ask for the part, newest first. */
    @Query("""
            select r from PurchaseRequest r
            where r.status in :statuses
              and exists (select l.id from PurchaseRequestLine l where l.purchaseRequest = r and l.partId = :partId)
            order by r.number desc""")
    List<PurchaseRequest> findCovering(@Param("partId") UUID partId,
            @Param("statuses") Collection<PurchaseRequestStatus> statuses, Limit limit);

    /** Which requests in one of the statuses ask for these parts. */
    @Query("""
            select l.partId as partId, r.id as requestId, r.number as number, r.status as status
            from PurchaseRequestLine l join l.purchaseRequest r
            where l.partId in :partIds and r.status in :statuses
            order by r.number""")
    List<PartRequest> findRequestsOf(@Param("partIds") Collection<UUID> partIds,
            @Param("statuses") Collection<PurchaseRequestStatus> statuses);

    @Query("select r.status as status, count(r) as requests from PurchaseRequest r group by r.status")
    List<StatusCount> countByStatus();

    /** What the outstanding goods should cost. */
    @Query("""
            select coalesce(sum((l.quantity - l.quantityReceived) * l.estimatedUnitCost), 0)
            from PurchaseRequestLine l where l.purchaseRequest.status in :statuses""")
    BigDecimal sumOutstandingCost(@Param("statuses") Collection<PurchaseRequestStatus> statuses);

    interface PartQuantity {

        UUID getPartId();

        BigDecimal getQuantity();
    }

    interface PartRequest {

        UUID getPartId();

        UUID getRequestId();

        long getNumber();

        PurchaseRequestStatus getStatus();
    }

    interface StatusCount {

        PurchaseRequestStatus getStatus();

        long getRequests();
    }
}
