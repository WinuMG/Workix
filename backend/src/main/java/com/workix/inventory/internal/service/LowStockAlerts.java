package com.workix.inventory.internal.service;

import com.workix.inventory.StockBelowMinimum;
import com.workix.inventory.internal.domain.SparePart;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Announces a part that became low on stock. Call it in the transaction that changed the part, with the part's row
 * locked: the event is stored with the change and is not sent when the change rolls back.
 */
@Component
class LowStockAlerts {

    private final ApplicationEventPublisher events;

    LowStockAlerts(ApplicationEventPublisher events) {
        this.events = events;
    }

    /** @param wasLow whether the part was already low before the change; only crossing the level is announced */
    void check(SparePart part, boolean wasLow) {
        if (!wasLow && part.isLowStock()) {
            events.publishEvent(new StockBelowMinimum(UUID.randomUUID(), part.getOrganizationId(), part.getId(),
                    part.getPartNumber(), part.getName(), part.getUnit(), part.available(), part.getMinimumStock()));
        }
    }
}
