package com.workix.inventory;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Stock and parts cost of the current organization for analytics (US-12.1, US-12.2).
 */
public interface InventoryFigures {

    /**
     * What the parts of each work order cost: everything issued to it at the weighted average cost of that moment,
     * less what was given back (FR-08). Orders without parts are left out.
     */
    Map<UUID, BigDecimal> partsCost(Collection<UUID> workOrderIds);

    /** @param limit how many of the parts that are low to name, those that miss the most first */
    LowStock lowStock(int limit);

    /**
     * @param parts      active parts whose available stock is at or below their minimum stock
     * @param outOfStock those of them with nothing available
     */
    record LowStock(long parts, long outOfStock, List<LowPart> lowest) {
    }

    record LowPart(UUID id, String partNumber, String name, String unit, BigDecimal available,
            BigDecimal minimumStock) {
    }
}
