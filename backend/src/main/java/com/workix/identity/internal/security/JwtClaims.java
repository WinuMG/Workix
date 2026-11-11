package com.workix.identity.internal.security;

import com.workix.identity.internal.auth.AccessTokenService;
import com.workix.shared.tenant.TenantContext;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;

import java.util.Locale;
import java.util.UUID;

/**
 * Checks for the claims every request relies on. A token without a valid user id ({@code sub}) or organization
 * ({@code org}) is rejected as invalid (401), instead of failing later with a 500 or running without an
 * organization. Only our signing key can produce such a token, so this guards against our own bugs and key misuse.
 */
final class JwtClaims {

    private JwtClaims() {
    }

    static OAuth2TokenValidator<Jwt> subjectIsUserId() {
        return new JwtClaimValidator<Object>(JwtClaimNames.SUB, value -> uuid(value) != null);
    }

    static OAuth2TokenValidator<Jwt> organizationIsValid() {
        return new JwtClaimValidator<Object>(AccessTokenService.ORGANIZATION_CLAIM,
                value -> TenantContext.isValidOrganizationId(uuid(value)));
    }

    /** The value as a UUID, or {@code null} when it is missing or not a UUID string. */
    static UUID uuid(Object value) {
        if (!(value instanceof String text)) {
            return null;
        }
        try {
            UUID parsed = UUID.fromString(text);
            // UUID.fromString accepts short forms such as "1-1-1-1-1"; only the canonical form is valid.
            return parsed.toString().equals(text.toLowerCase(Locale.ROOT)) ? parsed : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
