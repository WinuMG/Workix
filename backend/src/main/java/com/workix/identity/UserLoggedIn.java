package com.workix.identity;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/** A user logged in with email and password. The audit trail records it (US-14.1). */
public record UserLoggedIn(UUID eventId, UUID organizationId, UUID userId) implements OrganizationScopedEvent {
}
