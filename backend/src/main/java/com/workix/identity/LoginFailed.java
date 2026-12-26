package com.workix.identity;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A login with the email of a known user was refused. The audit trail records it (US-14.1). Logins with an email
 * nobody has belong to no organization and are only logged.
 */
public record LoginFailed(UUID eventId, UUID organizationId, UUID userId, Reason reason)
        implements OrganizationScopedEvent {

    public enum Reason {
        /** The password was wrong. */
        WRONG_PASSWORD,
        /** The password was wrong once too often: the account is now locked for a while. */
        LOCKED_OUT,
        /** The account was already locked after earlier failures. */
        ACCOUNT_LOCKED,
        /** The account is deactivated. */
        ACCOUNT_DISABLED
    }
}
