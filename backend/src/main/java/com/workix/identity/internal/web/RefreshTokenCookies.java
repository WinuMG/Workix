package com.workix.identity.internal.web;

import com.workix.identity.internal.auth.IdentityProperties;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Builds the refresh token cookie: HttpOnly (JavaScript cannot read it), Secure, SameSite=Strict, and only
 * sent to the auth endpoints.
 */
@Component
class RefreshTokenCookies {

    private final IdentityProperties.RefreshToken settings;
    private final Clock clock;

    RefreshTokenCookies(IdentityProperties properties, Clock clock) {
        this.settings = properties.refreshToken();
        this.clock = clock;
    }

    String name() {
        return settings.cookieName();
    }

    ResponseCookie create(String value, Instant expiresAt) {
        Duration maxAge = Duration.between(clock.instant(), expiresAt);
        return base(value).maxAge(maxAge.isNegative() ? Duration.ZERO : maxAge).build();
    }

    ResponseCookie clear() {
        return base("").maxAge(Duration.ZERO).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(settings.cookieName(), value)
                .httpOnly(true)
                .secure(settings.cookieSecure())
                .sameSite("Strict")
                .path(settings.cookiePath());
    }
}
