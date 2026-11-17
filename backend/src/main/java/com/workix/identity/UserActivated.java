package com.workix.identity;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A deactivated user was activated again and can log in.
 *
 * @param activatedBy the administrator who did it
 */
public record UserActivated(UUID eventId, UUID organizationId, UUID userId, UUID activatedBy)
        implements OrganizationScopedEvent {
}
