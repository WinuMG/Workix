package com.workix.workorder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Implemented by the inventory module (US-09.2): the spare parts issued to a work order that were neither returned
 * nor recorded as consumed. A work order cannot be cancelled while there are any (US-05.3, FR-04). Until inventory
 * exists no implementation is registered and nothing is outstanding.
 * <p>
 * Called inside the cancelling transaction and the organization's scope.
 */
public interface IssuedParts {

    /** @return empty when every issued part was returned or recorded as consumed */
    List<OutstandingPart> outstanding(UUID workOrderId);

    /**
     * @param quantity issued and not yet returned or consumed, in {@code unit}
     */
    record OutstandingPart(String partNumber, String description, BigDecimal quantity, String unit) {
    }
}
