package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A completed failure investigation was reopened: by a manager (US-10.2), because an action did not work (US-10.4) or
 * because a similar failure happened again (US-10.6).
 * The failure reports it covers cannot close until it is complete again.
 *
 * @param capaActionId the action that did not work; empty for the other reasons
 * @param reopenedBy   who reopened it; empty when the effectiveness check did
 */
public record InvestigationReopened(UUID eventId, UUID organizationId, UUID investigationId, long number,
        String reason, UUID capaActionId, UUID reopenedBy) implements OrganizationScopedEvent {
}
