package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentDowntimeCost.DowntimeCost;
import com.workix.equipment.EquipmentDowntimeCost.Source;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * FR-02: the equipment's own downtime cost per hour, otherwise its department's, otherwise the organization default.
 */
final class DowntimeCostRule {

    private DowntimeCostRule() {
    }

    /**
     * @param equipmentRate    the equipment's own rate, or {@code null}
     * @param departmentRate   the rate of the equipment's department, or {@code null} (also when it has none)
     * @param organizationRate the organization default, never {@code null}
     */
    static DowntimeCost resolve(BigDecimal equipmentRate, BigDecimal departmentRate, BigDecimal organizationRate) {
        if (equipmentRate != null) {
            return new DowntimeCost(equipmentRate, Source.EQUIPMENT);
        }
        if (departmentRate != null) {
            return new DowntimeCost(departmentRate, Source.DEPARTMENT);
        }
        return new DowntimeCost(Objects.requireNonNull(organizationRate, "organizationRate"), Source.ORGANIZATION);
    }
}
