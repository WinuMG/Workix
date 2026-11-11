package com.workix.identity.internal.security;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.internal.auth.AccessTokenService;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reads the current user from the verified access token of the request.
 */
@Component
class JwtCurrentUserProvider implements CurrentUserProvider {

    @Override
    public Optional<CurrentUser> current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return Optional.empty();
        }
        return Optional.of(toCurrentUser(jwt));
    }

    @Override
    public CurrentUser require() {
        return current().orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Not logged in."));
    }

    static CurrentUser toCurrentUser(Jwt jwt) {
        Set<Permission> permissions = EnumSet.noneOf(Permission.class);
        List<String> codes = jwt.getClaimAsStringList(AccessTokenService.PERMISSIONS_CLAIM);
        if (codes != null) {
            for (String code : codes) {
                // Ignore permissions this version does not know (a newer token during a rolling deploy).
                try {
                    permissions.add(Permission.valueOf(code));
                } catch (IllegalArgumentException ignored) {
                    // unknown permission
                }
            }
        }
        return new CurrentUser(
                UUID.fromString(jwt.getSubject()),
                UUID.fromString(jwt.getClaimAsString(AccessTokenService.ORGANIZATION_CLAIM)),
                jwt.getClaimAsString(AccessTokenService.EMAIL_CLAIM),
                permissions);
    }
}
