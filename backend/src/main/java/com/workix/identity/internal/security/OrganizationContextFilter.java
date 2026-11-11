package com.workix.identity.internal.security;

import com.workix.identity.internal.auth.AccessTokenService;
import com.workix.shared.tenant.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Runs the rest of an authenticated request in the organization scope of its access token, so every query in the
 * request only sees that organization's records (specification 8.4). The organization comes only from the
 * verified token; headers, query parameters, paths and bodies are never consulted.
 * <p>
 * Requests without a valid token (or with a token that has no valid {@code org} claim, which the decoder already
 * rejects) run without a scope: they cannot read or write organization-owned records.
 * <p>
 * Login, refresh and logout are skipped: they work without an access token and find the organization from the
 * submitted email or refresh token themselves, so a token sent along must not decide it.
 */
final class OrganizationContextFilter extends OncePerRequestFilter {

    private final RequestMatcher credentialEndpoints;

    OrganizationContextFilter(RequestMatcher credentialEndpoints) {
        this.credentialEndpoints = credentialEndpoints;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return credentialEndpoints.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        UUID organizationId = organizationOf(SecurityContextHolder.getContext().getAuthentication());
        if (organizationId == null) {
            chain.doFilter(request, response);
            return;
        }
        try {
            TenantContext.runAs(organizationId, () -> chain.doFilter(request, response));
        } catch (IOException | ServletException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new ServletException(e);
        }
    }

    static UUID organizationOf(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return null;
        }
        UUID organizationId = JwtClaims.uuid(jwt.getClaimAsString(AccessTokenService.ORGANIZATION_CLAIM));
        return TenantContext.isValidOrganizationId(organizationId) ? organizationId : null;
    }
}
