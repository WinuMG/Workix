package com.workix.organization;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * Someone joined or left a maintenance team (US-03.3). The audit trail records it.
 *
 * @param userId the employee
 * @param joined {@code true} when they were added, {@code false} when they were removed
 */
public record TeamMembershipChanged(UUID eventId, UUID organizationId, UUID teamId, String teamName, UUID userId,
        boolean joined, UUID changedBy) implements OrganizationScopedEvent {
}
