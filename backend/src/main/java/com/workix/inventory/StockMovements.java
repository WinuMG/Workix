package com.workix.inventory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to the current organization's stock movements for the inventory movement report (US-12.3). Call it inside
 * the organization's scope.
 */
public interface StockMovements {

    /** The part's number and name; empty when it does not exist in the current organization. */
    Optional<String> partLabel(UUID partId);

    /** @param partId {@code null} for all parts */
    long count(Instant from, Instant to, UUID partId);

    /**
     * The movements of {@code [from, to)}, oldest first. They are all in memory, so ask for a long period in parts.
     *
     * @param partId {@code null} for all parts
     */
    List<Movement> between(Instant from, Instant to, UUID partId);

    /**
     * @param type             RECEIPT, ISSUE, RETURN or ADJUSTMENT
     * @param quantity         in is positive, out negative
     * @param unitCost         what one unit was worth in this movement
     * @param adjustmentReason only for an adjustment
     * @param workOrderId      only for parts issued to or returned from a work order
     * @param performedBy      {@code null} when the system did it
     */
    record Movement(UUID id, Instant at, String partNumber, String partName, String unit, String type,
            BigDecimal quantity, BigDecimal unitCost, BigDecimal quantityAfter, String adjustmentReason,
            String reference, String notes, UUID workOrderId, UUID performedBy) {
    }
}
