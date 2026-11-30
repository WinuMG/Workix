package com.workix.equipment;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to the current organization's equipment for other modules (specification 8.2: a module never reads
 * another module's tables), for example to check that a work order's equipment exists and is not retired. Another
 * organization's ids are simply not found.
 */
public interface EquipmentCatalog {

    Optional<EquipmentSummary> find(UUID id);

    /** The equipment with these ids; ids that are not found are left out. */
    Map<UUID, EquipmentSummary> findAll(Collection<UUID> ids);

    /** A component (a motor, a gearbox) of the organization's equipment; empty when not found. */
    Optional<ComponentSummary> findComponent(UUID componentId);

    /** @param active deactivated components stay in history but are not chosen for new reports */
    record ComponentSummary(UUID id, UUID equipmentId, String name, boolean active) {
    }

    /** @param assetCode the organization's own reference, for example {@code PRS-01} */
    record EquipmentSummary(UUID id, String assetCode, String name, EquipmentStatus status,
            Criticality criticality) {

        public boolean retired() {
            return status == EquipmentStatus.RETIRED;
        }
    }
}
