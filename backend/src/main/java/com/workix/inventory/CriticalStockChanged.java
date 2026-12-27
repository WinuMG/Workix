package com.workix.inventory;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A critical spare (FR-08) fell below its minimum stock, or is no longer below it. Published once each time it crosses
 * the line, unlike {@link StockBelowMinimum}, which is about every part and already sent when a part reaches its
 * minimum. The recommendation rule CRITICAL_STOCK_LOW runs on it (US-13.1).
 *
 * @param belowMinimum {@code false} when enough is available again, or the part is no longer an active critical spare
 */
public record CriticalStockChanged(UUID eventId, UUID organizationId, UUID partId, boolean belowMinimum)
        implements OrganizationScopedEvent {
}
