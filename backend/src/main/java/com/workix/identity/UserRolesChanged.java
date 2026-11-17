package com.workix.identity;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.Set;
import java.util.UUID;

/**
 * The roles of a user changed (including the roles given to a new user). The user gets the new permissions at
 * their next token refresh.
 *
 * @param previousRoles role codes before the change (empty for a new user)
 * @param newRoles      role codes after the change
 */
public record UserRolesChanged(UUID eventId, UUID organizationId, UUID userId, UUID changedBy,
        Set<String> previousRoles, Set<String> newRoles) implements OrganizationScopedEvent {

    public UserRolesChanged {
        previousRoles = Set.copyOf(previousRoles);
        newRoles = Set.copyOf(newRoles);
    }
}
