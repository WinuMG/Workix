package com.workix.identity.internal.security;

import com.workix.identity.PermissionDenied;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.security.authorization.AuthorizationEventPublisher;
import org.springframework.security.authorization.SpringAuthorizationEventPublisher;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

/**
 * Turns Spring Security's denials into {@link PermissionDenied}, which the audit trail records (US-14.1, sub-task
 * 14.1.4). Only denials of a logged-in user count: a request without a valid token is answered 401 and belongs to
 * no organization.
 * <p>
 * The {@link AuthorizationEventPublisher} bean makes both {@code @RequiresPermission} (method security) and the
 * request rules publish {@link AuthorizationDeniedEvent}; granted decisions are not published.
 */
@Configuration(proxyBeanMethods = false)
class PermissionDeniedPublisher {

    private final ApplicationEventPublisher events;

    PermissionDeniedPublisher(ApplicationEventPublisher events) {
        this.events = events;
    }

    @Bean
    static AuthorizationEventPublisher authorizationEventPublisher(ApplicationEventPublisher publisher) {
        return new SpringAuthorizationEventPublisher(publisher);
    }

    @EventListener
    void on(AuthorizationDeniedEvent<?> denied) {
        Authentication authentication = denied.getAuthentication().get();
        UUID organizationId = OrganizationContextFilter.organizationOf(authentication);
        if (organizationId == null) {
            return;
        }
        UUID userId = JwtClaims.uuid(((Jwt) authentication.getPrincipal()).getSubject());
        if (userId == null) {
            return;
        }
        HttpServletRequest request = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes
                servlet ? servlet.getRequest() : null;
        events.publishEvent(new PermissionDenied(UUID.randomUUID(), organizationId, userId,
                request == null ? null : request.getMethod(),
                request == null ? null : request.getRequestURI()));
    }
}
