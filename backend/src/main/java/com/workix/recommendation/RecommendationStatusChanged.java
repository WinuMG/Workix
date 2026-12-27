package com.workix.recommendation;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A recommendation was accepted, rejected, completed or expired (US-13.2). The audit trail records it.
 *
 * @param changedBy who decided; empty when the application did
 * @param reason    the note of the decision, or why it expired; can be empty
 */
public record RecommendationStatusChanged(UUID eventId, UUID organizationId, UUID recommendationId, long number,
        RecommendationRule rule, RecommendationStatus previousStatus, RecommendationStatus newStatus, UUID changedBy,
        String reason) implements OrganizationScopedEvent {
}
