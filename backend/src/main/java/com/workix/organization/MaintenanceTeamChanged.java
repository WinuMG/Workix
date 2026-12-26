package com.workix.organization;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * An administrator created, renamed, deactivated or activated a maintenance team (US-03.3). The audit trail records
 * it.
 *
 * @param previousName the name before the change; empty for a new team
 */
public record MaintenanceTeamChanged(UUID eventId, UUID organizationId, UUID teamId, Change change,
        String previousName, String name, UUID changedBy) implements OrganizationScopedEvent {

    public enum Change {
        CREATED,
        UPDATED,
        DEACTIVATED,
        ACTIVATED
    }
}
