package com.workix.identity.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.internal.domain.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Request and response bodies of the role and permission endpoints. */
final class RoleDtos {

    private RoleDtos() {
    }

    record CreateRoleRequest(
            @NotBlank @Size(max = 100) String name,
            @Size(max = 255) String description,
            @NotNull Set<@NotNull Permission> permissions) {
    }

    record UpdateRoleRequest(
            @NotBlank @Size(max = 100) String name,
            @Size(max = 255) String description,
            @NotNull Set<@NotNull Permission> permissions,
            @NotNull Long version) {
    }

    /**
     * @param code      fixed when the role is created; this is what access tokens carry
     * @param standard  one of the six standard roles: editable, but cannot be deleted
     * @param userCount how many users (active or not) hold the role
     */
    record RoleResponse(UUID id, String code, String name, String description, boolean standard,
            List<Permission> permissions, long userCount, Instant createdAt, Instant updatedAt, long version) {

        static RoleResponse of(Role role, long userCount) {
            return new RoleResponse(role.getId(), role.getCode(), role.getName(), role.getDescription(),
                    role.isStandard(), role.getPermissions().stream().sorted().toList(), userCount,
                    role.getCreatedAt(), role.getUpdatedAt(), role.getVersion());
        }
    }

    record PermissionResponse(Permission code, String description) {
    }
}
