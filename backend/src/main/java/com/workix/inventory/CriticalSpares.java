package com.workix.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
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
     * On how many days of the period less than today's minimum stock was on hand when the day ended (US-13.4). What was
     * reserved on a past day is not recorded, so this counts the stock on hand, not what was available.
     *
     * @param from the first day
     * @param to   the last day
     * @param zone the factory's time zone
     */
    int daysBelowMinimum(UUID partId, LocalDate from, LocalDate to, ZoneId zone);

    /**
     * @param critical     marked as a critical spare
     * @param available    on hand and not reserved for work orders
     * @param toOrder      how much to order, counting what is on order already: up to the maximum stock, or without one
     *                     the reorder quantity; zero when enough is on its way
     * @param belowMinimum an active critical spare with less than the minimum available
     */
    record SpareStock(UUID id, String partNumber, String name, String unit, boolean critical, BigDecimal onHand,
            BigDecimal reserved, BigDecimal available, BigDecimal minimumStock, BigDecimal toOrder, boolean belowMinimum) {
    }
}
