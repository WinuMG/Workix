package com.workix.identity;

import java.util.UUID;

/**
 * Gives a newly registered organization its access control (US-03.4): a copy of the six standard roles and its
 * first System Administrator.
 * <p>
 * Call it inside the new organization's scope ({@code TenantContext.runAs}) and inside the transaction that
 * creates the organization, so a failure (for example an email that is already in use) leaves nothing behind.
 */
public interface OrganizationAccessSetup {

    /**
     * @return the id of the new administrator
     * @throws com.workix.shared.error.ConflictException {@link IdentityErrorCode#EMAIL_ALREADY_IN_USE} when another
     *                                                   user already has the email
     */
    UUID createStandardRolesAndAdministrator(String email, String fullName, String password);
}
