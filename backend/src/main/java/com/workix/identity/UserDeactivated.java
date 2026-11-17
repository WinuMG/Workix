package com.workix.identity;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A user was deactivated: they can no longer log in, and every session they had was ended.
 *
 * @param deactivatedBy the administrator who did it
 */
public record UserDeactivated(UUID eventId, UUID organizationId, UUID userId, UUID deactivatedBy)
        implements OrganizationScopedEvent {
}
