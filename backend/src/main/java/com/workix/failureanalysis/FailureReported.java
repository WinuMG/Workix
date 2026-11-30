package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * A breakdown was reported (specification 8.3). Its corrective work order already exists ({@code workOrderId}).
 * Downtime (US-06.2) opens an unplanned downtime event at {@code failedAt} when the equipment stopped; analytics,
 * recommendations, notifications and the audit trail react to it too.
 *
 * @param componentId empty when the reporter did not name a component
 * @param severity    the ratings as reported (1 to 5)
 */
public record FailureReported(UUID eventId, UUID organizationId, UUID failureReportId, long number,
        UUID equipmentId, UUID componentId, FailureCategory category, int severity, int productionImpact,
        int safetyRisk, boolean equipmentStopped, Instant failedAt, UUID workOrderId, UUID reportedBy)
        implements OrganizationScopedEvent {
}
