package com.workix.identity.internal.management;

import com.workix.identity.IdentityErrorCode;
import com.workix.identity.Permission;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.domain.UserAccountRepository;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.ConflictException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Checks shared by user and role management. Both run inside the caller's transaction, so a failed check rolls the
 * whole change back.
 */
@Component
class AccessGuards {

    private static final String EMAIL_CONSTRAINT = "uk_app_user_email";

    private final UserAccountRepository users;

    AccessGuards(UserAccountRepository users) {
        this.users = users;
    }

    /**
     * Saves the user, turning a clash with another user's email into 409 {@code EMAIL_ALREADY_IN_USE}. Emails are
     * unique across all organizations, but the organization filter hides other organizations' users, so the
     * database constraint is the only check that sees them.
     */
    UserAccount saveUser(UserAccount user) {
        try {
            return users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            if (violates(e, EMAIL_CONSTRAINT)) {
                throw new ConflictException(IdentityErrorCode.EMAIL_ALREADY_IN_USE,
                        "A user with this email address already exists.");
            }
            throw e;
        }
    }

    /**
     * Rejects a change that leaves no active user who can manage users, or none who can manage roles: nobody could
     * then repair the organization's access.
     */
    void requireAdministratorRemains() {
        users.flush();
        if (users.countActiveWithPermission(Permission.USER_MANAGE) == 0
                || users.countActiveWithPermission(Permission.ROLE_MANAGE) == 0) {
            throw new BusinessRuleException(IdentityErrorCode.LAST_ADMINISTRATOR,
                    "This change would leave no active user who can manage users and roles.");
        }
    }

    private static boolean violates(Throwable error, String constraint) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && constraint.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
