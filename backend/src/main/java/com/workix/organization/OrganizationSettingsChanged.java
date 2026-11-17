package com.workix.organization;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.Map;
import java.util.UUID;

/**
 * An administrator changed the organization settings (specification 8.2). The priority engine starts a new algorithm
 * version when a {@code priorityWeights.*} value changed, and the audit trail records the change.
 *
 * @param previousValues the changed settings before the change, by name (for example
 *                       {@code "priorityWeights.safety" -> "0.25"}); an absent optional value is an empty string
 * @param newValues      the same settings after the change
 */
public record OrganizationSettingsChanged(UUID eventId, UUID organizationId, UUID changedBy,
        Map<String, String> previousValues, Map<String, String> newValues) implements OrganizationScopedEvent {

    public OrganizationSettingsChanged {
        previousValues = Map.copyOf(previousValues);
        newValues = Map.copyOf(newValues);
    }
}
