package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A failure report moved to another status because its work order moved on or its ratings were corrected (US-06.3).
 * The audit trail records it.
 *
 * @param changedBy who changed the work order or the ratings; empty when the system did
 */
public record FailureReportStatusChanged(UUID eventId, UUID organizationId, UUID failureReportId, long number,
        FailureReportStatus previousStatus, FailureReportStatus newStatus, UUID workOrderId, UUID changedBy)
        implements OrganizationScopedEvent {
}
