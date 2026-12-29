package com.workix.inventory;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A purchase request was created or took its next step (specification 8.3, FR-08). The approvers are told about a
 * submitted one and the requester about the decision (FR-11); the audit trail records every step.
 *
 * @param number         shown as PR-000042
 * @param previousStatus empty for a new request
 * @param changedBy      who did it
 * @param reason         the note given with the decision, or why it was cancelled or closed; empty when none was given
 */
public record PurchaseRequestStatusChanged(UUID eventId, UUID organizationId, UUID purchaseRequestId, long number,
        PurchaseRequestStatus previousStatus, PurchaseRequestStatus newStatus, UUID requestedBy, UUID changedBy,
        String reason) implements OrganizationScopedEvent {
}
