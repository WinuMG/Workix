package com.workix.shared.internal.web;

import com.workix.shared.web.RequestMetadata;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Gives every request an id ({@link RequestMetadata}), before security runs, so even refused logins and denied
 * requests carry one: kept on the request, in the log context and in the {@code X-Request-Id} response header.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = RequestMetadata.idFor(request.getHeader(RequestMetadata.HEADER));
        request.setAttribute(RequestMetadata.ATTRIBUTE, id);
        response.setHeader(RequestMetadata.HEADER, id);
        MDC.put(RequestMetadata.ATTRIBUTE, id);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(RequestMetadata.ATTRIBUTE);
        }
    }
}
