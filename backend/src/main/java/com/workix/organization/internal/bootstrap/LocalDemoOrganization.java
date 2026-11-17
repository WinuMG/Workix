package com.workix.organization.internal.bootstrap;

import com.workix.organization.internal.domain.FactoryDetails;
import com.workix.organization.internal.domain.Organization;
import com.workix.organization.internal.domain.OrganizationRepository;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.shared.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Local development only ({@code local} profile): gives the demo organization (the one the identity module's demo
 * users belong to) its factory details and default settings, when it has none yet.
 */
@Component
@Profile("local")
class LocalDemoOrganization implements ApplicationRunner {

    private final OrganizationRepository organizations;
    private final OrganizationSettingsRepository settings;
    private final TransactionTemplate tx;
    private final UUID organizationId;

    LocalDemoOrganization(OrganizationRepository organizations, OrganizationSettingsRepository settings,
            TransactionTemplate tx, @Value("${workix.identity.demo.organization-id}") UUID organizationId) {
        this.organizations = organizations;
        this.settings = settings;
        this.tx = tx;
        this.organizationId = organizationId;
    }

    @Override
    public void run(ApplicationArguments args) {
        TenantContext.runAs(organizationId, () -> tx.executeWithoutResult(status -> {
            if (organizations.findCurrent().isEmpty()) {
                organizations.save(new Organization(
                        new FactoryDetails("Demo Factory", null, null, null, null, null)));
            }
            if (settings.findCurrent().isEmpty()) {
                settings.save(new OrganizationSettings(SettingsValues.defaults("UTC", "USD")));
            }
        }));
    }
}
