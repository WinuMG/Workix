package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A corrective or preventive action was given to an owner with a due date (US-10.4), when created or when the owner
 * changed; the owner is notified.
 */
public record CapaActionAssigned(UUID eventId, UUID organizationId, UUID capaActionId, UUID investigationId,
        CapaActionType type, UUID ownerId, LocalDate dueDate, UUID assignedBy) implements OrganizationScopedEvent {
}
