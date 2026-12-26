package com.workix.equipment;

import com.workix.equipment.EquipmentDowntimeCost.DowntimeCost;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Where the current organization's equipment stands and what an hour of its downtime costs, for reports over many
 * machines at once. Retired equipment is included: its past still counts.
 */
public interface EquipmentPlacements {

    /** The equipment with these ids; ids that are not found are left out. */
    Map<UUID, EquipmentPlacement> findAll(Collection<UUID> ids);

    /**
     * @param departmentId   the department it belongs to now; empty when it has none
     * @param departmentName empty when it has no department
     * @param downtimeCost   the rate that applies (FR-02): its own, its department's or the organization default
     */
    record EquipmentPlacement(UUID id, String assetCode, String name, UUID departmentId, String departmentName,
            DowntimeCost downtimeCost) {
    }
}
