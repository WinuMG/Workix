package com.workix.inventory.internal.service;

import org.hibernate.exception.ConstraintViolationException;

/**
 * Tells which database constraint rejected a write. Two requests can pass the "is it free?" check at the same time;
 * the unique constraint is the only check that sees both, so its violation is turned into the same 409.
 */
final class Constraints {

    private Constraints() {
    }

    static boolean violates(Throwable error, String constraint) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && constraint.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
