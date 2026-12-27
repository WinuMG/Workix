package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.List;
import java.util.UUID;

/**
 * A failure investigation found its root cause and its actions are done (US-10.2). The failure reports it covers can
 * close; analytics and recommendations learn the root cause.
 *
 * @param category         the kind of failure; empty when a recommendation about the equipment led to it (US-13.3)
 * @param failureReportIds the reports it covers
 */
public record InvestigationCompleted(UUID eventId, UUID organizationId, UUID investigationId, long number,
        UUID equipmentId, FailureCategory category, RootCauseCategory rootCauseCategory,
        List<UUID> failureReportIds, UUID completedBy) implements OrganizationScopedEvent {
}
