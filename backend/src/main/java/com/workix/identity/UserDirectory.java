package com.workix.identity;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Read access to the current organization's users for other modules, for example to show who a work order is
 * assigned to or to offer the technicians it can be assigned to. Another organization's users are simply not found.
 */
public interface UserDirectory {

    /** The users with these ids, active or not; ids that are not found are left out. */
    Map<UUID, UserSummary> findUsers(Collection<UUID> ids);

    /** Every user of the organization, active or not, by name. */
    List<UserSummary> allUsers();

    /** Active users who hold the permission through at least one of their roles, by name. */
    List<UserSummary> activeUsersWith(Permission permission);

    /** @param active deactivated users cannot log in and should not get new work */
    record UserSummary(UUID id, String fullName, String email, boolean active, Set<Permission> permissions) {

        public UserSummary {
            permissions = Set.copyOf(permissions);
        }

        public boolean hasPermission(Permission permission) {
            return permissions.contains(permission);
        }
    }
}
