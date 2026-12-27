package com.workix.inventory.internal.service;

import com.workix.inventory.CriticalStockChanged;
import com.workix.inventory.StockBelowMinimum;
import com.workix.inventory.internal.domain.SparePart;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Announces a part that became low on stock, and a critical spare that fell below its minimum or is back. Call it in
 * the transaction that changed the part, with the part's row locked: the event is stored with the change and is not
 * sent when the change rolls back.
 */
@Component
class LowStockAlerts {

    private final ApplicationEventPublisher events;

    LowStockAlerts(ApplicationEventPublisher events) {
        this.events = events;
    }

    /**
     * How a part's stock stood before a change.
     *
     * @param low             at or below the reorder level
     * @param criticallyShort a critical spare below its minimum
     */
    record Level(boolean low, boolean criticallyShort) {

        static final Level FINE = new Level(false, false);
    }

    static Level levelOf(SparePart part) {
        return new Level(part.isLowStock(), part.isCriticallyShort());
    }

    /** @param before the part's level before the change; only crossing a level is announced */
    void check(SparePart part, Level before) {
        if (!before.low() && part.isLowStock()) {
            events.publishEvent(new StockBelowMinimum(UUID.randomUUID(), part.getOrganizationId(), part.getId(),
                    part.getPartNumber(), part.getName(), part.getUnit(), part.available(), part.getMinimumStock()));
        }
        checkCritical(part, before);
    }

    /** Only the critical spare part of {@link #check}. */
    void checkCritical(SparePart part, Level before) {
        if (before.criticallyShort() != part.isCriticallyShort()) {
            events.publishEvent(new CriticalStockChanged(UUID.randomUUID(), part.getOrganizationId(), part.getId(),
                    part.isCriticallyShort()));
        }
    }
}
