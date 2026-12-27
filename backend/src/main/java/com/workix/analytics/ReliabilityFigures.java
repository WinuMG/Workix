package com.workix.analytics;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The reliability of the current organization's equipment over some days, for the recommendation rules and their review
 * (US-13.3, US-13.4). The definitions are those of the reliability reports (FR-09, US-12.1), so a recommendation never
 * disagrees with a report about the same days.
 */
public interface ReliabilityFigures {

    /**
     * Every piece of equipment that was in service or down in the period.
     *
     * @param from the first day, in the factory's time zone
     * @param to   the last day; days still to come count for nothing
     */
    List<EquipmentFigures> between(LocalDate from, LocalDate to);

    /** One piece of equipment; empty when it does not exist, or was neither in service nor down in the period. */
    Optional<EquipmentFigures> between(LocalDate from, LocalDate to, UUID equipmentId);

    /**
     * @param failures     breakdowns that stopped the equipment
     * @param operating    how long it ran
     * @param mtbf         mean time between failures; {@code null} without failures
     * @param repairs      finished repairs of breakdowns
     * @param mttr         mean time to repair; {@code null} without repairs
     * @param unplanned    unplanned downtime
     * @param downtimeCost what that cost, in {@code currency}
     */
    record EquipmentFigures(UUID equipmentId, int failures, Duration operating, Duration mtbf, int repairs,
            Duration mttr, Duration unplanned, BigDecimal downtimeCost, String currency) {
    }
}
