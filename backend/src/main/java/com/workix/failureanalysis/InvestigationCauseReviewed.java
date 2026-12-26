package com.workix.failureanalysis;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A possible cause on an investigation's fishbone diagram was confirmed, ruled out or taken back to possible (US-10.5).
 *
 * @param number the investigation's number
 */
public record InvestigationCauseReviewed(UUID eventId, UUID organizationId, UUID investigationId, long number,
        UUID causeId, RootCauseCategory heading, CauseStatus previousStatus, CauseStatus newStatus,
        UUID reviewedBy) implements OrganizationScopedEvent {
}
