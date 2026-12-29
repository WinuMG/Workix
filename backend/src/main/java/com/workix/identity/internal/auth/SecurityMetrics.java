package com.workix.identity.internal.auth;

import com.workix.identity.LoginFailed;
import com.workix.identity.PermissionDenied;
import com.workix.identity.RefreshTokenReuseDetected;
import com.workix.identity.UserLoggedIn;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Counts what the security dashboard shows, as the metric {@code workix.security.events} (US-15.2): logins, refused
 * logins with their reason, denied permissions and stolen sessions.
 * <p>
 * The numbers carry no user, organization, email or address: who it was is in the audit trail, which only people of
 * that organization can read. Every counter exists from the start, because an alert cannot see a counter go from
 * "missing" to one.
 */
@Component
class SecurityMetrics {

    static final String NAME = "workix.security.events";

    private static final String NO_REASON = "none";
    private static final String UNKNOWN_EMAIL = "unknown_email";

    private final MeterRegistry registry;

    SecurityMetrics(MeterRegistry registry) {
        this.registry = registry;
        counter("login_succeeded", NO_REASON);
        counter("login_failed", UNKNOWN_EMAIL);
        for (LoginFailed.Reason reason : LoginFailed.Reason.values()) {
            counter("login_failed", tag(reason));
        }
        counter("permission_denied", NO_REASON);
        counter("refresh_token_reused", NO_REASON);
    }

    /** Nobody has this email, so there is no organization to publish an event for. */
    void unknownEmail() {
        counter("login_failed", UNKNOWN_EMAIL).increment();
    }

    @EventListener
    void on(UserLoggedIn event) {
        counter("login_succeeded", NO_REASON).increment();
    }

    @EventListener
    void on(LoginFailed event) {
        counter("login_failed", tag(event.reason())).increment();
    }

    @EventListener
    void on(PermissionDenied event) {
        counter("permission_denied", NO_REASON).increment();
    }

    @EventListener
    void on(RefreshTokenReuseDetected event) {
        counter("refresh_token_reused", NO_REASON).increment();
    }

    /** Returns the same counter for the same tags. */
    private Counter counter(String type, String reason) {
        return Counter.builder(NAME)
                .description("Logins, refused logins, denied permissions and reused refresh tokens")
                .tag("type", type)
                .tag("reason", reason)
                .register(registry);
    }

    private static String tag(LoginFailed.Reason reason) {
        return reason.name().toLowerCase(Locale.ROOT);
    }
}
