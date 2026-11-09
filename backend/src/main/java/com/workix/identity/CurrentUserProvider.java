package com.workix.identity;

import java.util.Optional;

/**
 * Gives other modules the logged-in user (and so the organization) of the current request.
 * <pre>{@code
 * UUID organizationId = currentUserProvider.require().organizationId();
 * }</pre>
 */
public interface CurrentUserProvider {

    /** The current user, or empty when the request is not authenticated. */
    Optional<CurrentUser> current();

    /**
     * The current user.
     *
     * @throws org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
     *         (returned as 401) when the request is not authenticated
     */
    CurrentUser require();
}
