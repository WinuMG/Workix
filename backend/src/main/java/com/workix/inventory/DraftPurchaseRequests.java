package com.workix.inventory;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Creates draft purchase requests for another module: accepting a recommendation about a low critical spare leads to
 * one (US-13.3).
 * <p>
 * Purchase requests themselves are US-09.4. Until that story provides a bean of this type, callers find none and
 * accepting such a recommendation is only an acknowledgement.
 */
public interface DraftPurchaseRequests {

    /**
     * Creates a draft in the current transaction, or returns the open request that already covers the part.
     *
     * @param reason why it is needed, for the person who approves it
     * @return the purchase request's id
     */
    UUID create(UUID partId, BigDecimal quantity, String reason, UUID requestedBy);

    /** The purchase requests with these ids; ids that are not found are left out. */
    Map<UUID, PurchaseRequestSummary> findAll(Collection<UUID> ids);

    /**
     * @param numberLabel how people refer to it
     * @param status      the purchase request's own status, for example {@code DRAFT}
     * @param withdrawn   rejected or cancelled: nothing will be ordered
     */
    record PurchaseRequestSummary(UUID id, String numberLabel, String status, boolean withdrawn) {
    }
}
