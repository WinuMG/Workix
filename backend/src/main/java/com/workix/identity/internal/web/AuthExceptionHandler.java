package com.workix.identity.internal.web;

import com.workix.identity.IdentityErrorCode;
import com.workix.identity.internal.auth.AuthenticationFailedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

/**
 * Turns refused logins and refreshes into Problem Details with an {@link IdentityErrorCode}.
 * <p>
 * When the refresh token is no longer usable the cookie is deleted too. It is kept for
 * {@code REFRESH_TOKEN_ROTATED}, because the browser already holds the newer token.
 */
@RestControllerAdvice(assignableTypes = AuthController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class AuthExceptionHandler {

    /** Looked up lazily: web slice tests load every controller advice but not this component. */
    private final ObjectProvider<RefreshTokenCookies> cookies;

    AuthExceptionHandler(ObjectProvider<RefreshTokenCookies> cookies) {
        this.cookies = cookies;
    }

    @ExceptionHandler(AuthenticationFailedException.class)
    ResponseEntity<ProblemDetail> handle(AuthenticationFailedException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setProperty("code", ex.getErrorCode().name());
        problem.setInstance(URI.create(request.getRequestURI()));

        ResponseEntity.BodyBuilder response = ResponseEntity.status(ex.getStatus());
        if (ex.getRetryAfter() != null) {
            response.header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, ex.getRetryAfter().toSeconds())));
        }
        if (ex.getErrorCode() == IdentityErrorCode.INVALID_REFRESH_TOKEN
                || ex.getErrorCode() == IdentityErrorCode.REFRESH_TOKEN_REUSED) {
            response.header(HttpHeaders.SET_COOKIE, cookies.getObject().clear().toString());
        }
        return response.body(problem);
    }
}
