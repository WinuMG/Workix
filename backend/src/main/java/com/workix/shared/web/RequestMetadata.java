package com.workix.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Where the current HTTP request came from, for the audit trail (US-14.1): its request id and the client's IP
 * address. Both are empty on threads without a request, such as scheduled jobs and asynchronous event listeners.
 * <p>
 * Every request gets an id: the caller's {@value #HEADER} header when it is a plausible id, otherwise a new one. The
 * response carries it back and every log line of the request shows it, so a user's report, the logs and the audit
 * entries can be matched up.
 */
public final class RequestMetadata {

    /** Request and response header with the request id. */
    public static final String HEADER = "X-Request-Id";

    /** Request attribute and log (MDC) key holding the id. */
    public static final String ATTRIBUTE = "requestId";

    /** Ids from callers: letters, digits, '-', '_', '.' and ':', at most 100 characters (the audit column size). */
    private static final Pattern ACCEPTED_ID = Pattern.compile("[A-Za-z0-9._:-]{1,100}");

    private RequestMetadata() {
    }

    /** The id of the current request. */
    public static Optional<String> requestId() {
        return currentRequest().map(request -> request.getAttribute(ATTRIBUTE)).map(Object::toString);
    }

    /**
     * The address the request came from. Behind a reverse proxy this is the proxy's address unless the server is set
     * to trust forwarded headers ({@code server.forward-headers-strategy}).
     */
    public static Optional<String> clientIp() {
        return currentRequest().map(HttpServletRequest::getRemoteAddr);
    }

    /** The caller's id when it is acceptable, otherwise a new random one. */
    public static String idFor(String fromCaller) {
        return fromCaller != null && ACCEPTED_ID.matcher(fromCaller).matches()
                ? fromCaller
                : UUID.randomUUID().toString();
    }

    private static Optional<HttpServletRequest> currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet
                ? Optional.of(servlet.getRequest())
                : Optional.empty();
    }
}
