package com.workix.shared.error;

/**
 * A lifecycle action is not allowed from the record's current status, for example starting a work order that
 * is already {@code CLOSED} (409 {@code INVALID_STATE_TRANSITION}).
 */
public class InvalidStateTransitionException extends ConflictException {

    public InvalidStateTransitionException(String resource, Object currentState, String action) {
        super(CommonErrorCode.INVALID_STATE_TRANSITION,
                "Cannot " + action + " " + resource + " in status " + currentState + ".");
    }
}
