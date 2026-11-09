package com.workix.identity;

import java.util.Set;
import java.util.UUID;

/**
 * The logged-in user making the current request, taken from the verified access token.
 *
 * @param userId         the user's id
 * @param organizationId the organization the user belongs to; use it to scope every query to one tenant
 * @param email          the user's email address
 * @param permissions    what the user is allowed to do
 */
public record CurrentUser(UUID userId, UUID organizationId, String email, Set<Permission> permissions) {

    public CurrentUser {
        permissions = Set.copyOf(permissions);
    }

    public boolean hasPermission(Permission permission) {
        return permissions.contains(permission);
    }
}
