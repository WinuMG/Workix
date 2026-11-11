package com.workix.shared.tenant;

import org.hibernate.cfg.MultiTenancySettings;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;

/**
 * Turns on Hibernate's discriminator multi-tenancy ({@code @TenantId}) with {@link TenantContext} as the source of
 * the organization, makes repositories of organization-owned records fail outside a scope, and runs listeners of
 * {@link OrganizationScopedEvent}s in the event's organization. Picked up by component scanning; test fixture
 * applications outside {@code com.workix} import it explicitly.
 */
@Configuration(proxyBeanMethods = false)
public class TenantConfiguration {

    @Bean
    HibernatePropertiesCustomizer tenantIdentifierResolverCustomizer() {
        OrganizationTenantResolver resolver = new OrganizationTenantResolver();
        return properties -> properties.put(MultiTenancySettings.MULTI_TENANT_IDENTIFIER_RESOLVER, resolver);
    }

    @Bean
    static TenantRepositoryGuard tenantRepositoryGuard() {
        return new TenantRepositoryGuard();
    }

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static OrganizationScopedListenerAdvisor organizationScopedListenerAdvisor() {
        return new OrganizationScopedListenerAdvisor();
    }
}
