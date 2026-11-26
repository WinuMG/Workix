package com.workix.organization.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.organization.internal.domain.OrganizationRepository;
import com.workix.shared.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Lists organization ids in system scope, which is the only way to see past the organization filter. The system
 * scope covers just this one read-only query, and only ids leave it. Allow-listed in {@code TenantArchitectureTest}.
 */
@Service
class OrganizationDirectoryService implements OrganizationDirectory {

    private final OrganizationRepository organizations;
    private final TransactionTemplate readOnly;

    OrganizationDirectoryService(OrganizationRepository organizations, PlatformTransactionManager transactionManager) {
        this.organizations = organizations;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    @Override
    public List<UUID> organizationIds() {
        // The scope starts before the transaction, so Hibernate opens the session without the organization filter.
        return TenantContext.callAsSystem(() -> readOnly.execute(status -> organizations.findAllOrganizationIds()));
    }
}
