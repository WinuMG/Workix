package com.workix.identity.internal.domain;

import java.util.UUID;

/**
 * A user's id and organization, found in system scope before the organization is known (login).
 */
public record AccountReference(UUID userId, UUID organizationId) {
}
