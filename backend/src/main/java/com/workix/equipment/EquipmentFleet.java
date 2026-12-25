package com.workix.equipment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Everything analytics needs to know about the current organization's equipment (FR-09, US-12.1), read in one go:
 * how long each piece has been in service and what an hour of its downtime costs. Retired equipment is included,
 * because it counts in the periods in which it still ran.
 */
public interface EquipmentFleet {

    /** All equipment, by asset code. */
    List<FleetEquipment> all();

    /** One piece of equipment; empty when it does not exist in the current organization. */
    Optional<FleetEquipment> find(UUID equipmentId);

    /**
     * @param installationDate    the first day it could run, or {@code null} when not recorded
     * @param retiredAt           {@code null} while it is in service
     * @param downtimeCostPerHour as {@link EquipmentDowntimeCost} works it out: its own rate, otherwise its
     *                            department's, otherwise the organization default
     */
    record FleetEquipment(UUID id, String assetCode, String name, LocalDate installationDate, Instant retiredAt,
            BigDecimal downtimeCostPerHour) {
    }
}
