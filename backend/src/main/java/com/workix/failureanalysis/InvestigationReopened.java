package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A completed failure investigation was reopened (US-10.2, US-10.4), by a manager or because an action did not work.
 * The failure reports it covers cannot close until it is complete again.
 *
 * @param capaActionId the action that did not work; empty when a manager reopened it
 * @param reopenedBy   who reopened it
 */
public record InvestigationReopened(UUID eventId, UUID organizationId, UUID investigationId, long number,
        String reason, UUID capaActionId, UUID reopenedBy) implements OrganizationScopedEvent {
}
