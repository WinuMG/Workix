package com.workix.identity.internal.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Settings under {@code workix.identity}.
 *
 * @param jwt          access token signing and lifetime
 * @param refreshToken refresh token lifetime and cookie
 * @param login        failed-login limit
 */
@Validated
@ConfigurationProperties("workix.identity")
public record IdentityProperties(
        @NotNull(message = "workix.identity.jwt.secret must be set") @Valid Jwt jwt,
        @DefaultValue @Valid RefreshToken refreshToken,
        @DefaultValue @Valid Login login) {

    /**
     * @param secret         Base64-encoded HMAC key of at least 32 bytes (HS256). Required; outside local
     *                       development supply it through the {@code WORKIX_IDENTITY_JWT_SECRET} environment
     *                       variable. Generate one with {@code openssl rand -base64 32}.
     * @param issuer         the {@code iss} claim
     * @param accessTokenTtl how long an access token is valid
     */
    public record Jwt(
            @NotBlank(message = "workix.identity.jwt.secret must be set") String secret,
            @DefaultValue("workix") @NotBlank String issuer,
            @DefaultValue("15m") @NotNull Duration accessTokenTtl) {
    }

    /**
     * @param ttl          how long a refresh token is valid; every refresh issues a new one with a new expiry
     * @param reuseGrace   a token replaced less than this long ago is answered with {@code REFRESH_TOKEN_ROTATED}
     *                     instead of ending the session (two browser tabs refreshing at the same moment);
     *                     reuse after that ends the session
     * @param cookieName   name of the HttpOnly cookie that carries the refresh token
     * @param cookiePath   the browser only sends the cookie to these endpoints
     * @param cookieSecure send the cookie over HTTPS only; keep {@code true} except on plain-HTTP setups
     */
    public record RefreshToken(
            @DefaultValue("7d") @NotNull Duration ttl,
            @DefaultValue("10s") @NotNull Duration reuseGrace,
            @DefaultValue("workix_refresh") @NotBlank String cookieName,
            @DefaultValue("/api/v1/auth") @NotBlank String cookiePath,
            @DefaultValue("true") boolean cookieSecure) {
    }

    /**
     * @param maxFailedAttempts wrong passwords in a row before the account is locked
     * @param lockDuration      how long the account stays locked
     */
    public record Login(
            @DefaultValue("5") @Min(1) int maxFailedAttempts,
            @DefaultValue("15m") @NotNull Duration lockDuration) {
    }
}
