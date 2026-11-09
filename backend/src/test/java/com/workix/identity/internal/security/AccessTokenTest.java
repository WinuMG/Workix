package com.workix.identity.internal.security;

import com.workix.identity.CurrentUser;
import com.workix.identity.Permission;
import com.workix.identity.internal.auth.AccessTokenService;
import com.workix.identity.internal.auth.AccessTokenService.AccessToken;
import com.workix.identity.internal.auth.IdentityProperties;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Access tokens are signed, carry the user's organization and permissions, and stop working when they expire.
 * Uses the real encoder and decoder from {@link SecurityConfiguration}, without starting Spring.
 */
class AccessTokenTest {

    static final Instant T0 = Instant.parse("2026-11-02T08:00:00Z");
    static final String SECRET = "dGVzdC1vbmx5LXdvcmtpeC1qd3Qtc2lnbmluZy1rZXktMzItYnl0ZXM=";

    final MutableClock clock = new MutableClock(T0);
    final SecurityConfiguration config = new SecurityConfiguration();
    final IdentityProperties properties = properties(SECRET, "workix");
    final AccessTokenService tokens = new AccessTokenService(config.jwtEncoder(properties), properties, clock);
    final JwtDecoder decoder = config.jwtDecoder(properties, clock);
    final UserAccount user = user();

    @Test
    void tokenCarriesUserOrganizationAndPermissions() {
        AccessToken token = tokens.issue(user);

        Jwt jwt = decoder.decode(token.value());
        CurrentUser current = JwtCurrentUserProvider.toCurrentUser(jwt);

        assertThat(token.expiresAt()).isEqualTo(T0.plus(Duration.ofMinutes(15)));
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
        assertThat(current.userId()).isEqualTo(user.getId());
        assertThat(current.organizationId()).isEqualTo(user.getOrganizationId());
        assertThat(current.email()).isEqualTo("tech@example.com");
        assertThat(current.permissions()).isEmpty();
    }

    @Test
    void permissionsBecomeAuthoritiesWithoutRolePrefix() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256").subject(UUID.randomUUID().toString())
                .claim(AccessTokenService.PERMISSIONS_CLAIM, java.util.List.of("WORK_ORDER_READ", "EQUIPMENT_READ"))
                .build();

        var authentication = config.jwtAuthenticationConverter().convert(jwt);

        // Spring Security also adds FACTOR_BEARER (how the user authenticated); no ROLE_ authorities exist.
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .contains(Permission.WORK_ORDER_READ.name(), Permission.EQUIPMENT_READ.name())
                .noneMatch(authority -> authority.startsWith("ROLE_"));
    }

    @Test
    void tokenIsValidUntilItExpires() {
        String token = tokens.issue(user).value();

        clock.advance(Duration.ofMinutes(15).minusSeconds(1));
        assertThat(decoder.decode(token).getSubject()).isEqualTo(user.getId().toString());

        clock.advance(Duration.ofSeconds(2));
        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = tokens.issue(user).value();
        String[] parts = token.split("\\.");
        String forgedPayload = parts[1].substring(0, parts[1].length() - 2) + (parts[1].endsWith("A") ? "BA" : "AA");

        assertThatThrownBy(() -> decoder.decode(parts[0] + "." + forgedPayload + "." + parts[2]))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        IdentityProperties other = properties("b3RoZXIta2V5LW90aGVyLWtleS1vdGhlci1rZXktMzJieXRlcw==", "workix");
        String foreign = new AccessTokenService(config.jwtEncoder(other), other, clock).issue(user).value();

        assertThatThrownBy(() -> decoder.decode(foreign)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() {
        IdentityProperties other = properties(SECRET, "someone-else");
        String foreign = new AccessTokenService(config.jwtEncoder(other), other, clock).issue(user).value();

        assertThatThrownBy(() -> decoder.decode(foreign)).isInstanceOf(JwtValidationException.class);
    }

    @Test
    void shortOrMissingSecretIsRefusedAtStartup() {
        IdentityProperties weak = properties("dG9vLXNob3J0", "workix");

        assertThatThrownBy(() -> config.jwtEncoder(weak))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }

    static IdentityProperties properties(String secret, String issuer) {
        return new IdentityProperties(
                new IdentityProperties.Jwt(secret, issuer, Duration.ofMinutes(15)),
                new IdentityProperties.RefreshToken(Duration.ofDays(7), Duration.ofSeconds(10), "workix_refresh",
                        "/api/v1/auth", true),
                new IdentityProperties.Login(5, Duration.ofMinutes(15)));
    }

    static UserAccount user() {
        UserAccount user = new UserAccount(UUID.randomUUID(), "tech@example.com", "{noop}x", "Tech");
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }
}
