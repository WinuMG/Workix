package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * The same kind of failure happened on the same equipment as often as the organization allows within its window
 * (US-10.1). An investigation was opened for it ({@code investigationId}); notifications and the audit trail react.
 *
 * @param failureReportId the report that reached the limit
 * @param failureCount    how many failures of this kind are in the window, this one included
 */
public record RepeatFailureDetected(UUID eventId, UUID organizationId, UUID investigationId, UUID failureReportId,
        UUID equipmentId, FailureCategory category, int failureCount, int threshold, int windowDays)
        implements OrganizationScopedEvent {
}
