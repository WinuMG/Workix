package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A failure investigation was assigned to an investigator with a due date (US-10.2); the investigator is notified.
 *
 * @param number     shown as INV-000042
 * @param assignedBy the maintenance manager who assigned it
 */
public record InvestigationAssigned(UUID eventId, UUID organizationId, UUID investigationId, long number,
        UUID investigatorId, LocalDate dueDate, UUID assignedBy) implements OrganizationScopedEvent {
}
