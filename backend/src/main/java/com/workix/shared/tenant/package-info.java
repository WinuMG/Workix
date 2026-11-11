/**
 * Multi-tenancy: which organization the current thread works for ({@link com.workix.shared.tenant.TenantContext}),
 * base classes for organization-owned records, and the marker for organization-scoped events.
 * <p>
 * The Hibernate wiring (tenant resolver, repository guard, listener scope) is package-private here and not part of
 * the API.
 */
@NamedInterface("tenant")
package com.workix.shared.tenant;

import org.springframework.modulith.NamedInterface;
