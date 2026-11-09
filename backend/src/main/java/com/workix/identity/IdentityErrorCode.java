package com.workix.identity;

import com.workix.shared.error.ErrorCode;

/**
 * Error codes returned by the login, refresh and logout endpoints.
 */
public enum IdentityErrorCode implements ErrorCode {

    /** 401: wrong email or password (deliberately does not say which). */
    INVALID_CREDENTIALS,
    /** 401: correct password, but the account has been disabled by an administrator. */
    ACCOUNT_DISABLED,
    /** 429: too many failed logins; the account is locked for a while (see the Retry-After header). */
    TOO_MANY_LOGIN_ATTEMPTS,
    /** 401: the refresh token is missing, unknown, expired or revoked. The user must log in again. */
    INVALID_REFRESH_TOKEN,
    /**
     * 401: the refresh token was already replaced a moment ago (for example by another browser tab). The
     * client should retry once with the newer token the browser now holds.
     */
    REFRESH_TOKEN_ROTATED,
    /** 401: an old refresh token was used again; the session was ended on every device as a precaution. */
    REFRESH_TOKEN_REUSED
}
