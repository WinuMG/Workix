package com.workix.shared.internal.web;

import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.CommonErrorCode;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.DomainException;
import com.workix.shared.error.ErrorCode;
import com.workix.shared.error.NotFoundException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns every error into an RFC 9457 Problem Details response ({@code application/problem+json}) with two
 * extra members:
 * <ul>
 *   <li>{@code code}: stable machine-readable error code (always present)</li>
 *   <li>{@code errors}: list of {@code {field, message}} for validation failures</li>
 * </ul>
 * Status mapping (API conventions, section 11): 400 malformed or invalid request, 404 not found (including
 * other organizations' records), 409 invalid state transition or stale version, 422 business rule broken,
 * 500 unexpected error (details are logged, never returned).
 * <p>
 * Spring MVC's own exceptions (unreadable body, unknown route, wrong method, ...) are handled by the
 * {@link ResponseEntityExceptionHandler} base class and get their {@code code} in
 * {@link #createResponseEntity}.
 * <p>
 * Spring Security's {@code AuthenticationException} becomes 401 {@code AUTHENTICATION_REQUIRED} and
 * {@code AccessDeniedException} 403 {@code ACCESS_DENIED}. The security filter chain forwards its own 401/403
 * here too, so they have the same format.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class ProblemDetailsExceptionHandler extends ResponseEntityExceptionHandler {

    static final String CODE = "code";
    static final String ERRORS = "errors";

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailsExceptionHandler.class);

    @ExceptionHandler(DomainException.class)
    ResponseEntity<Object> handleDomainException(DomainException ex, WebRequest request) {
        HttpStatus status = switch (ex) {
            case NotFoundException ignored -> HttpStatus.NOT_FOUND;
            case ConflictException ignored -> HttpStatus.CONFLICT;
            case BusinessRuleException ignored -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
        log.debug("Domain exception: {} {}", ex.getErrorCode().name(), ex.getMessage());
        return problem(ex, status, ex.getErrorCode(), ex.getMessage(), request);
    }

    /** Concurrent update detected by the JPA {@code @Version} check on flush. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<Object> handleOptimisticLock(OptimisticLockingFailureException ex, WebRequest request) {
        log.debug("Optimistic lock failure", ex);
        return problem(ex, HttpStatus.CONFLICT, CommonErrorCode.STALE_VERSION,
                "The record was changed by someone else. Reload it and try again.", request);
    }

    /**
     * A database constraint rejected the change. Modules should check their rules first and throw a specific
     * exception; this is the safety net. The SQL error is logged but never returned to the client.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, WebRequest request) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return problem(ex, HttpStatus.CONFLICT, CommonErrorCode.DATA_CONFLICT,
                "The change conflicts with existing data.", request);
    }

    /** {@code sort} names a property that does not exist on the entity. */
    @ExceptionHandler(PropertyReferenceException.class)
    ResponseEntity<Object> handleInvalidSort(PropertyReferenceException ex, WebRequest request) {
        return problem(ex, HttpStatus.BAD_REQUEST, CommonErrorCode.INVALID_SORT_PROPERTY,
                "Cannot sort by '" + ex.getPropertyName() + "'.", request);
    }

    /** Bean Validation failure raised by a {@code @Validated} service method. */
    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException ex, WebRequest request) {
        List<ValidationError> errors = ex.getConstraintViolations().stream()
                .map(v -> new ValidationError(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return validationProblem(ex, errors, request);
    }

    /** Missing, expired or invalid access token. The detail never says which, to avoid helping attackers. */
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Object> handleAuthentication(AuthenticationException ex, WebRequest request) {
        log.debug("Authentication failed: {}", ex.getMessage());
        return problem(ex, HttpStatus.UNAUTHORIZED, CommonErrorCode.AUTHENTICATION_REQUIRED,
                "Log in to continue.", request);
    }

    /** Logged in, but without the permission the endpoint requires. */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
        log.debug("Access denied for {}: {}", describe(request), ex.getMessage());
        return problem(ex, HttpStatus.FORBIDDEN, CommonErrorCode.ACCESS_DENIED,
                "You do not have permission to do this.", request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        log.error("Unexpected error processing {}", describe(request), ex);
        return problem(ex, HttpStatus.INTERNAL_SERVER_ERROR, CommonErrorCode.INTERNAL_ERROR,
                "An unexpected error occurred.", request);
    }

    /** {@code @Valid @RequestBody} failed. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ValidationError> errors = new ArrayList<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(e -> errors.add(new ValidationError(e.getField(), e.getDefaultMessage())));
        ex.getBindingResult().getGlobalErrors()
                .forEach(e -> errors.add(new ValidationError(null, e.getDefaultMessage())));
        return validationProblem(ex, errors, request);
    }

    /** Constraints on {@code @PathVariable}, {@code @RequestParam} etc. (method validation) failed. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ValidationError> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            if (result instanceof ParameterErrors parameterErrors) {
                parameterErrors.getFieldErrors()
                        .forEach(e -> errors.add(new ValidationError(e.getField(), e.getDefaultMessage())));
            } else {
                String parameter = result.getMethodParameter().getParameterName();
                result.getResolvableErrors()
                        .forEach(e -> errors.add(new ValidationError(parameter, e.getDefaultMessage())));
            }
        });
        return validationProblem(ex, errors, request);
    }

    /** Unknown route. Spring's default detail ("No static resource ...") is confusing for API clients. */
    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(NoResourceFoundException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return problem(ex, HttpStatus.NOT_FOUND, CommonErrorCode.NOT_FOUND,
                "No endpoint " + ex.getHttpMethod() + " /" + ex.getResourcePath() + ".", request);
    }

    /**
     * Final step for every response built by this handler or its base class: adds {@code code} (derived from
     * the status when a more specific handler did not set one) and {@code instance} (the request path).
     */
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            if (problem.getProperties() == null || !problem.getProperties().containsKey(CODE)) {
                problem.setProperty(CODE, defaultCode(statusCode).name());
            }
            if (problem.getInstance() == null && request instanceof ServletWebRequest servletRequest) {
                problem.setInstance(URI.create(servletRequest.getRequest().getRequestURI()));
            }
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    private ResponseEntity<Object> validationProblem(Exception ex, List<ValidationError> errors,
            WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Request validation failed.");
        problem.setProperty(CODE, CommonErrorCode.VALIDATION_FAILED.name());
        problem.setProperty(ERRORS, errors);
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    private ResponseEntity<Object> problem(Exception ex, HttpStatus status, ErrorCode code, String detail,
            WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty(CODE, code.name());
        return handleExceptionInternal(ex, problem, new HttpHeaders(), status, request);
    }

    private static ErrorCode defaultCode(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> CommonErrorCode.MALFORMED_REQUEST;
            case 401 -> CommonErrorCode.AUTHENTICATION_REQUIRED;
            case 403 -> CommonErrorCode.ACCESS_DENIED;
            case 404 -> CommonErrorCode.NOT_FOUND;
            case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
            case 406 -> CommonErrorCode.NOT_ACCEPTABLE;
            case 409 -> CommonErrorCode.DATA_CONFLICT;
            case 415 -> CommonErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case 422 -> CommonErrorCode.BUSINESS_RULE_VIOLATION;
            default -> status.is4xxClientError() ? CommonErrorCode.REQUEST_REJECTED : CommonErrorCode.INTERNAL_ERROR;
        };
    }

    private static String describe(WebRequest request) {
        return request instanceof ServletWebRequest servletRequest
                ? servletRequest.getHttpMethod() + " " + servletRequest.getRequest().getRequestURI()
                : request.getDescription(false);
    }
}
