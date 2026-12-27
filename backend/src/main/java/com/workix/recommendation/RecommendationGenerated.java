package com.workix.recommendation;

import com.workix.shared.tenant.OrganizationScopedEvent;
import com.workix.workorder.WorkOrderPriority;

import java.util.UUID;

/**
 * A rule found something to recommend (specification 8.3). Published once per recommendation, not when its evidence is
 * updated. The audit trail records it; notifications can tell the people who decide.
 *
 * @param number    shown as REC-000042
 * @param subjectId the equipment or spare part, as {@code subject} says
 * @param summary   the finding in one sentence
 */
public record RecommendationGenerated(UUID eventId, UUID organizationId, UUID recommendationId, long number,
        RecommendationRule rule, RecommendationSubject subject, UUID subjectId, WorkOrderPriority priority,
        String summary) implements OrganizationScopedEvent {
}
