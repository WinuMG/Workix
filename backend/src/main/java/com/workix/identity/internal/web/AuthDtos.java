package com.workix.identity.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.internal.auth.AccessTokenService;
import com.workix.identity.internal.auth.AuthenticationService.Session;
import com.workix.identity.internal.auth.AuthenticationService.SessionUser;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Request and response bodies of the auth endpoints.
 */
final class AuthDtos {

    private AuthDtos() {
    }

    record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 128) String password) {

        /** Never print the password, for example in logs. */
        @Override
        public String toString() {
            return "LoginRequest[email=" + email + "]";
        }
    }

    /**
     * Returned by login and refresh. The refresh token is not in the body; it is set as an HttpOnly cookie.
     *
     * @param accessToken send as {@code Authorization: Bearer <accessToken>}; keep it in memory only
     * @param expiresIn   seconds until the access token expires
     */
    record TokenResponse(String accessToken, String tokenType, long expiresIn, Instant expiresAt,
            UserResponse user) {

        static TokenResponse of(Session session, Clock clock) {
            Instant expiresAt = session.accessToken().expiresAt();
            long expiresIn = Math.max(0, Duration.between(clock.instant(), expiresAt).toSeconds());
            return new TokenResponse(session.accessToken().value(), "Bearer", expiresIn, expiresAt,
                    UserResponse.of(session.user()));
        }
    }

    record UserResponse(UUID id, UUID organizationId, String email, String fullName, List<String> roles,
            List<String> permissions) {

        static UserResponse of(SessionUser user) {
            return new UserResponse(user.id(), user.organizationId(), user.email(), user.fullName(),
                    user.roles().stream().sorted().toList(),
                    user.permissions().stream().map(Permission::name).sorted().toList());
        }

        /** From the claims of a verified access token. */
        static UserResponse of(Jwt jwt) {
            return new UserResponse(
                    UUID.fromString(jwt.getSubject()),
                    UUID.fromString(jwt.getClaimAsString(AccessTokenService.ORGANIZATION_CLAIM)),
                    jwt.getClaimAsString(AccessTokenService.EMAIL_CLAIM),
                    jwt.getClaimAsString(AccessTokenService.NAME_CLAIM),
                    listClaim(jwt, AccessTokenService.ROLES_CLAIM),
                    listClaim(jwt, AccessTokenService.PERMISSIONS_CLAIM));
        }

        private static List<String> listClaim(Jwt jwt, String name) {
            List<String> values = jwt.getClaimAsStringList(name);
            return values == null ? List.of() : values.stream().sorted().toList();
        }
    }
}
