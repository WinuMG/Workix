package com.workix.identity.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    /** @param email an already normalized (lower-case) email, see {@link UserAccount#normalizeEmail} */
    Optional<UserAccount> findByEmail(String email);
}
