package com.workix.identity.internal.auth;

import com.workix.identity.Permission;
import com.workix.identity.internal.domain.UserAccount;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Issues short-lived, HMAC-signed JWT access tokens. The token carries everything a request needs (user,
 * organization and permissions), so checking it needs no database access.
 */
@Service
public class AccessTokenService {

    public static final String ORGANIZATION_CLAIM = "org";
    public static final String EMAIL_CLAIM = "email";
    public static final String NAME_CLAIM = "name";
    public static final String ROLES_CLAIM = "roles";
    public static final String PERMISSIONS_CLAIM = "perms";

    private final JwtEncoder encoder;
    private final IdentityProperties properties;
    private final Clock clock;

    public AccessTokenService(JwtEncoder encoder, IdentityProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    public AccessToken issue(UserAccount user) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.jwt().accessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .issuer(properties.jwt().issuer())
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(ORGANIZATION_CLAIM, user.getOrganizationId().toString())
                .claim(EMAIL_CLAIM, user.getEmail())
                .claim(NAME_CLAIM, user.getFullName())
                .claim(ROLES_CLAIM, user.getRoleCodes().stream().sorted().toList())
                .claim(PERMISSIONS_CLAIM, user.getPermissions().stream().map(Permission::name).sorted().toList())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AccessToken(value, expiresAt);
    }

    public record AccessToken(String value, Instant expiresAt) {
    }
}
