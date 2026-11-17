package com.workix.equipment;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The downtime cost per hour that applies to a piece of equipment (FR-02, FR-09): its own rate, otherwise its
 * department's, otherwise the organization default. Analytics multiplies unplanned downtime hours by it.
 */
public interface EquipmentDowntimeCost {

    /**
     * @throws com.workix.shared.error.NotFoundException when the equipment does not exist in the current organization
     */
    DowntimeCost of(UUID equipmentId);

    /** Where a downtime cost came from. */
    enum Source {
        EQUIPMENT,
        DEPARTMENT,
        ORGANIZATION
    }

    /** @param perHour in the organization's currency */
    record DowntimeCost(BigDecimal perHour, Source source) {
    }
}
