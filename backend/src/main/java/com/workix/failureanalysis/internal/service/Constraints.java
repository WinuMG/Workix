package com.workix.failureanalysis.internal.service;

import org.hibernate.exception.ConstraintViolationException;

import java.sql.SQLException;

/**
 * Tells which database constraint rejected a write. Two requests can pass the "does it overlap?" check at the same
 * time; the exclusion constraint is the only check that sees both, so its violation is turned into the same 422.
 * <p>
 * Hibernate names the constraint for unique, check and foreign key violations; for exclusion violations (SQL state
 * {@code 23P01}) the name is only in PostgreSQL's message, so that is checked too.
 */
final class Constraints {

    private static final String EXCLUSION_VIOLATION = "23P01";

    private Constraints() {
    }

    static boolean violates(Throwable error, String constraint) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && constraint.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
            if (cause instanceof SQLException sql && EXCLUSION_VIOLATION.equals(sql.getSQLState())
                    && sql.getMessage() != null && sql.getMessage().contains("\"" + constraint + "\"")) {
                return true;
            }
        }
        return false;
    }
}
