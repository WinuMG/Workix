package com.workix.identity;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * A logged-in user was refused a request for lack of a permission (403). The audit trail records it (US-14.1,
 * sub-task 14.1.4).
 *
 * @param method the HTTP method, for example {@code POST}; empty outside a request
 * @param path   the request path, for example {@code /api/v1/equipment}; empty outside a request
 */
public record PermissionDenied(UUID eventId, UUID organizationId, UUID userId, String method, String path)
        implements OrganizationScopedEvent {
}
