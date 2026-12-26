package com.workix.inventory;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A part became low on stock (specification 8.3): what is available fell to or below its reorder level. Published
 * once when the part crosses the level, not again while it stays low. Notifications tell the inventory managers
 * (FR-11).
 *
 * @param available    on hand minus reserved, after the change
 * @param minimumStock the reorder level
 */
public record StockBelowMinimum(UUID eventId, UUID organizationId, UUID partId, String partNumber, String partName,
        String unit, BigDecimal available, BigDecimal minimumStock) implements OrganizationScopedEvent {
}
