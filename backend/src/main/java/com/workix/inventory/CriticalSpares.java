package com.workix.inventory;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to the current organization's critical spares (FR-08) for the recommendation rules (US-13.1). Another
 * organization's ids are simply not found.
 */
public interface CriticalSpares {

    /** The active critical spares of which less than the minimum stock is available. */
    List<SpareStock> belowMinimum();

    /** Any part, critical or not. */
    Optional<SpareStock> find(UUID partId);

    /** The parts with these ids, critical or not; ids that are not found are left out. */
    Map<UUID, SpareStock> findAll(Collection<UUID> partIds);

    /**
     * @param available    on hand and not reserved for work orders
     * @param belowMinimum an active critical spare with less than the minimum available
     */
    record SpareStock(UUID id, String partNumber, String name, String unit, BigDecimal onHand, BigDecimal reserved,
            BigDecimal available, BigDecimal minimumStock, boolean belowMinimum) {
    }
}
