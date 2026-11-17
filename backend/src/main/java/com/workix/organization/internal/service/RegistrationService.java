package com.workix.organization.internal.service;

import com.workix.identity.OrganizationAccessSetup;
import com.workix.organization.internal.domain.FactoryDetails;
import com.workix.organization.internal.domain.Organization;
import com.workix.organization.internal.domain.OrganizationRepository;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.shared.tenant.TenantContext;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Registers a new organization (US-03.4): its factory details, its settings (the specification's defaults with the
 * chosen time zone and currency), its six standard roles and its first System Administrator. All of it is saved in
 * one transaction, so a failure (such as an email already in use) leaves nothing behind.
 * <p>
 * The organization's id is chosen here, never by the client.
 */
@Service
public class RegistrationService {

    private final Transactions transactions;

    RegistrationService(Transactions transactions) {
        this.transactions = transactions;
    }

    public record Administrator(String fullName, String email, String password) {

        @Override
        public String toString() {
            return "Administrator[email=" + email + "]";
        }
    }

    public record Registration(UUID organizationId, String name, UUID administratorId) {
    }

    public Registration register(FactoryDetails details, String timeZone, String currency,
            Administrator administrator) {
        UUID organizationId = UUID.randomUUID();
        // The organization scope must start before the transaction (see TenantContext).
        return TenantContext.callAs(organizationId,
                () -> transactions.register(organizationId, details, timeZone, currency, administrator));
    }

    @Component
    static class Transactions {

        private final OrganizationRepository organizations;
        private final OrganizationSettingsRepository settings;
        private final OrganizationAccessSetup accessSetup;

        Transactions(OrganizationRepository organizations, OrganizationSettingsRepository settings,
                OrganizationAccessSetup accessSetup) {
            this.organizations = organizations;
            this.settings = settings;
            this.accessSetup = accessSetup;
        }

        @Transactional
        public Registration register(UUID organizationId, FactoryDetails details, String timeZone, String currency,
                Administrator administrator) {
            Organization organization = organizations.save(new Organization(details));
            settings.save(new OrganizationSettings(SettingsValues.defaults(timeZone, currency)));
            UUID administratorId = accessSetup.createStandardRolesAndAdministrator(administrator.email(),
                    administrator.fullName(), administrator.password());
            return new Registration(organizationId, organization.details().name(), administratorId);
        }
    }
}
