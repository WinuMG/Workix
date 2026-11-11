package com.workix.shared.tenant;

import org.aopalliance.aop.Advice;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;

import java.lang.reflect.Method;

/**
 * Runs event listener methods ({@code @ApplicationModuleListener}, {@code @TransactionalEventListener},
 * {@code @EventListener}) for an {@link OrganizationScopedEvent} inside {@link TenantContext#runAs} for the event's
 * organization.
 * <p>
 * Asynchronous listeners run on another thread, and events re-sent by the event registry after a failure or
 * restart have no request behind them at all, so the organization is taken from the event itself, never from the
 * publishing thread.
 * <p>
 * Order: inside Spring Modulith's completion tracking ({@code HIGHEST_PRECEDENCE + 10}), which must see the
 * listener's outcome, and outside the transaction interceptor ({@code LOWEST_PRECEDENCE}), because the scope has
 * to exist before the listener's transaction opens its Hibernate session.
 */
final class OrganizationScopedListenerAdvisor extends AbstractPointcutAdvisor {

    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 20;

    private final Pointcut pointcut = new StaticMethodMatcherPointcut() {
        @Override
        public boolean matches(Method method, Class<?> targetClass) {
            return method.getParameterCount() >= 1
                    && OrganizationScopedEvent.class.isAssignableFrom(method.getParameterTypes()[0])
                    && AnnotatedElementUtils.hasAnnotation(method, EventListener.class);
        }
    };

    private final MethodInterceptor interceptor = invocation -> {
        if (invocation.getArguments()[0] instanceof OrganizationScopedEvent event) {
            return TenantContext.callAs(event.organizationId(), invocation::proceed);
        }
        return invocation.proceed();
    };

    OrganizationScopedListenerAdvisor() {
        setOrder(ORDER);
    }

    @Override
    public Pointcut getPointcut() {
        return pointcut;
    }

    @Override
    public Advice getAdvice() {
        return interceptor;
    }
}
