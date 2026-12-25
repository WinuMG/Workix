package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A maintenance manager checked whether a done action worked (US-10.4). When it did not ({@code effective} false) the
 * action is open again and its investigation was reopened.
 */
public record CapaActionVerified(UUID eventId, UUID organizationId, UUID capaActionId, UUID investigationId,
        boolean effective, UUID verifiedBy) implements OrganizationScopedEvent {
}
