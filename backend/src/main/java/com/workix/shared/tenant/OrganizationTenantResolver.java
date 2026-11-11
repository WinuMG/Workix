package com.workix.shared.tenant;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;

import java.util.UUID;

/**
 * Gives Hibernate the organization of {@link TenantContext} whenever a session opens.
 * <p>
 * Without a scope it returns an id that matches no row instead of throwing. Spring opens a Hibernate session for
 * every transaction, including ones that only use JDBC (the event registry, startup checks), so throwing here
 * would break code that never touches organization data. Code that does touch it still fails closed: reads find
 * nothing, repositories of organization-owned records throw ({@link TenantRepositoryGuard}), and writes throw
 * (the base classes' checks).
 */
final class OrganizationTenantResolver implements CurrentTenantIdentifierResolver<UUID> {

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        return TenantContext.tenantIdentifier();
    }

    /** Spring manages sessions per transaction; Hibernate's "current session" is not used. */
    @Override
    public boolean validateExistingCurrentSessions() {
        return false;
    }

    /** System scope sees all organizations (no filter); see {@link TenantContext#callAsSystem}. */
    @Override
    public boolean isRoot(UUID tenantId) {
        return TenantContext.SYSTEM.equals(tenantId);
    }
}
