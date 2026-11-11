package com.workix.shared.tenant;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.data.repository.core.support.RepositoryFactoryBeanSupport;

/**
 * Makes every repository of organization-owned records throw when it is used outside an organization scope.
 * Without this, such a call would silently find nothing (see {@link OrganizationTenantResolver}), which hides the
 * bug instead of reporting it.
 */
final class TenantRepositoryGuard implements BeanPostProcessor {

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof RepositoryFactoryBeanSupport<?, ?, ?> factoryBean) {
            factoryBean.addRepositoryFactoryCustomizer(factory -> factory.addRepositoryProxyPostProcessor(
                    (proxyFactory, information) -> {
                        if (isOrganizationOwned(information.getDomainType())) {
                            proxyFactory.addAdvice(new RequireScope());
                        }
                    }));
        }
        return bean;
    }

    static boolean isOrganizationOwned(Class<?> type) {
        return OrganizationOwnedEntity.class.isAssignableFrom(type)
                || OrganizationOwnedRecord.class.isAssignableFrom(type);
    }

    private static final class RequireScope implements MethodInterceptor {

        @Override
        public @Nullable Object invoke(MethodInvocation invocation) throws Throwable {
            if (!TenantContext.isActive() && invocation.getMethod().getDeclaringClass() != Object.class) {
                throw new IllegalStateException("No organization in context: "
                        + invocation.getMethod().getDeclaringClass().getSimpleName() + "."
                        + invocation.getMethod().getName() + " needs TenantContext.runAs(organizationId, ...).");
            }
            return invocation.proceed();
        }
    }
}
