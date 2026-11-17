package com.workix.identity.internal.web;

import com.workix.identity.internal.domain.Role;
import com.workix.identity.internal.domain.UserAccount;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Request and response bodies of the user endpoints. Passwords are accepted when a user is created, but never
 * returned by any endpoint.
 */
final class UserDtos {

    private UserDtos() {
    }

    record CreateUserRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 200) String fullName,
            @NotBlank @Size(min = 12, max = 128) String password,
            @NotNull Set<@NotNull UUID> roleIds) {

        /** Never print the password, for example in logs. */
        @Override
        public String toString() {
            return "CreateUserRequest[email=" + email + ", roleIds=" + roleIds + "]";
        }
    }

    record UpdateUserRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 200) String fullName,
            @NotNull Set<@NotNull UUID> roleIds,
            @NotNull Long version) {
    }

    record RoleReference(UUID id, String code, String name) {

        static RoleReference of(Role role) {
            return new RoleReference(role.getId(), role.getCode(), role.getName());
        }
    }

    /**
     * @param locked true while the account is locked after too many failed logins
     */
    record UserResponse(UUID id, String email, String fullName, boolean active, boolean locked,
            List<RoleReference> roles, Instant lastLoginAt, Instant createdAt, Instant updatedAt, long version) {

        static UserResponse of(UserAccount user, Instant now) {
            return new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.isEnabled(),
                    user.isLocked(now),
                    user.getRoles().stream().map(RoleReference::of)
                            .sorted(Comparator.comparing(RoleReference::name)).toList(),
                    user.getLastLoginAt(), user.getCreatedAt(), user.getUpdatedAt(), user.getVersion());
        }
    }
}
