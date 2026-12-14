package com.workix.equipment;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * The criticality of a piece of equipment was changed. Criticality is the C rating of every work order on the
 * equipment, so the priority engine recalculates its unfinished orders (US-07.1).
 *
 * @param changedBy the user who edited the equipment
 */
public record EquipmentCriticalityChanged(UUID eventId, UUID organizationId, UUID equipmentId, String assetCode,
        Criticality previousCriticality, Criticality newCriticality, UUID changedBy)
        implements OrganizationScopedEvent {
}
