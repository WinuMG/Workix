package com.workix.identity.internal.auth;

import com.workix.identity.IdentityErrorCode;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.Objects;

/**
 * Login, refresh or logout was refused. The message is shown to the user.
 */
public class AuthenticationFailedException extends RuntimeException {

    private final IdentityErrorCode errorCode;
    private final HttpStatus status;
    private final Duration retryAfter;

    private AuthenticationFailedException(IdentityErrorCode errorCode, HttpStatus status, String message,
            Duration retryAfter) {
        super(message);
        this.errorCode = Objects.requireNonNull(errorCode);
        this.status = Objects.requireNonNull(status);
        this.retryAfter = retryAfter;
    }

    static AuthenticationFailedException invalidCredentials() {
        return new AuthenticationFailedException(IdentityErrorCode.INVALID_CREDENTIALS, HttpStatus.UNAUTHORIZED,
                "The email or password is incorrect.", null);
    }

    static AuthenticationFailedException accountDisabled() {
        return new AuthenticationFailedException(IdentityErrorCode.ACCOUNT_DISABLED, HttpStatus.UNAUTHORIZED,
                "This account has been disabled. Contact your administrator.", null);
    }

    static AuthenticationFailedException tooManyAttempts(Duration retryAfter) {
        long minutes = Math.max(1, (retryAfter.toSeconds() + 59) / 60);
        return new AuthenticationFailedException(IdentityErrorCode.TOO_MANY_LOGIN_ATTEMPTS,
                HttpStatus.TOO_MANY_REQUESTS,
                "Too many failed login attempts. Try again in " + minutes + (minutes == 1 ? " minute." : " minutes."),
                retryAfter);
    }

    static AuthenticationFailedException invalidRefreshToken() {
        return new AuthenticationFailedException(IdentityErrorCode.INVALID_REFRESH_TOKEN, HttpStatus.UNAUTHORIZED,
                "Your session has ended. Please log in again.", null);
    }

    static AuthenticationFailedException refreshTokenRotated() {
        return new AuthenticationFailedException(IdentityErrorCode.REFRESH_TOKEN_ROTATED, HttpStatus.UNAUTHORIZED,
                "Your session was just renewed. Please retry.", null);
    }

    static AuthenticationFailedException refreshTokenReused() {
        return new AuthenticationFailedException(IdentityErrorCode.REFRESH_TOKEN_REUSED, HttpStatus.UNAUTHORIZED,
                "Your session has ended for security reasons. Please log in again.", null);
    }

    public IdentityErrorCode getErrorCode() {
        return errorCode;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** For 429 responses: how long until the client may try again; otherwise {@code null}. */
    public Duration getRetryAfter() {
        return retryAfter;
    }
}
