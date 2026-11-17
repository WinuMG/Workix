package com.workix.equipment;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A piece of equipment changed status (specification 8.2), for example when it was retired. The audit trail records
 * it, and the priority engine recalculates open work orders when equipment stops or restarts.
 *
 * @param changedBy the user who changed it
 * @param reason    why, when one was given (retirement always has one)
 */
public record EquipmentStatusChanged(UUID eventId, UUID organizationId, UUID equipmentId, String assetCode,
        EquipmentStatus previousStatus, EquipmentStatus newStatus, UUID changedBy, String reason)
        implements OrganizationScopedEvent {
}
