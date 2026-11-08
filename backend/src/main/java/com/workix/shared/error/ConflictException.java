package com.workix.shared.error;

/**
 * The request conflicts with the current state of the record (409).
 */
public non-sealed class ConflictException extends DomainException {

    public ConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
