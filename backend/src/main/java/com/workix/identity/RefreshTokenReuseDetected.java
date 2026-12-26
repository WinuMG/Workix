package com.workix.identity;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A refresh token that had already been used was presented again, a sign it was stolen: the whole session was
 * ended. The audit trail records it (US-14.1, sub-task 14.1.4).
 *
 * @param sessionId the session (refresh token family) that was ended
 */
public record RefreshTokenReuseDetected(UUID eventId, UUID organizationId, UUID userId, UUID sessionId)
        implements OrganizationScopedEvent {
}
