package com.workix.inventory;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A supplier was created, edited, deactivated or activated (US-09.3). The audit trail records it.
 *
 * @param previousName the name before the change; empty for a new supplier
 */
public record SupplierChanged(UUID eventId, UUID organizationId, UUID supplierId, Change change, String previousName,
        String name, UUID changedBy) implements OrganizationScopedEvent {

    public enum Change {
        CREATED,
        UPDATED,
        DEACTIVATED,
        ACTIVATED
    }
}
