package com.workix.shared.error;

import java.util.Objects;

/**
 * Base class for expected business failures. The HTTP status is chosen by the subclass:
 * <ul>
 *   <li>{@link NotFoundException}: 404</li>
 *   <li>{@link ConflictException} (including {@link InvalidStateTransitionException} and
 *       {@link StaleVersionException}): 409</li>
 *   <li>{@link BusinessRuleException}: 422</li>
 * </ul>
 * The message is returned to the client as the Problem Details {@code detail}, so it must be written for
 * end users and must never contain internal data (SQL, stack traces, other organizations' records).
 */
public abstract sealed class DomainException extends RuntimeException
        permits NotFoundException, ConflictException, BusinessRuleException {

    private final ErrorCode errorCode;

    protected DomainException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
