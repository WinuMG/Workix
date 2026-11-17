package com.workix.identity;

import com.workix.shared.error.ErrorCode;

/**
 * Error codes of the identity module: login, refresh and logout, and user and role management.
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
    REFRESH_TOKEN_REUSED,

    /** 409: another user already has this email address (emails identify users across the whole system). */
    EMAIL_ALREADY_IN_USE,
    /** 422: a role named in the request does not exist in the organization. */
    ROLE_NOT_FOUND,
    /** 409: the organization already has a role with this name. */
    ROLE_NAME_TAKEN,
    /** 422: the role is still assigned to users, so it cannot be deleted. */
    ROLE_IN_USE,
    /** 422: the six standard roles cannot be deleted (they can be edited). */
    STANDARD_ROLE_NOT_DELETABLE,
    /** 422: administrators cannot deactivate their own account. */
    CANNOT_DEACTIVATE_YOURSELF,
    /**
     * 422: the change would leave the organization without an active user who can manage users or roles, so
     * nobody could undo it.
     */
    LAST_ADMINISTRATOR
}
