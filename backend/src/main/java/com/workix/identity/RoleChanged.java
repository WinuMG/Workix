package com.workix.identity;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.Set;
import java.util.UUID;

/**
 * A role was created, edited or deleted. Users holding it get the new permissions at their next token refresh.
 *
 * @param previousPermissions permissions before the change (empty when created)
 * @param newPermissions      permissions after the change (empty when deleted)
 */
public record RoleChanged(UUID eventId, UUID organizationId, UUID roleId, String roleCode, Change change,
        UUID changedBy, Set<Permission> previousPermissions, Set<Permission> newPermissions)
        implements OrganizationScopedEvent {

    public RoleChanged {
        previousPermissions = Set.copyOf(previousPermissions);
        newPermissions = Set.copyOf(newPermissions);
    }

    public enum Change {
        CREATED, UPDATED, DELETED
    }
}
