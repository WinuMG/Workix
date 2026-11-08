package com.workix.shared.error;

/**
 * A business rule was broken (422), for example insufficient stock or overlapping downtime. Always use a
 * module-specific {@link ErrorCode} so clients can react to the exact rule.
 */
public non-sealed class BusinessRuleException extends DomainException {

    public BusinessRuleException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
