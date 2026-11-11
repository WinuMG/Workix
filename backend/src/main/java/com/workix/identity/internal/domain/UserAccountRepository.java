package com.workix.identity.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    /** @param email an already normalized (lower-case) email, see {@link UserAccount#normalizeEmail} */
    Optional<UserAccount> findByEmail(String email);

    /**
     * Which user and organization an email belongs to. Emails are unique across all organizations, so login runs
     * this in system scope to learn the organization before anything else happens.
     *
     * @param email an already normalized (lower-case) email
     */
    @Query("select new com.workix.identity.internal.domain.AccountReference(u.id, u.organizationId) "
            + "from UserAccount u where u.email = :email")
    Optional<AccountReference> findReferenceByEmail(@Param("email") String email);
}
