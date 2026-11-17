package com.workix.identity.internal.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    /**
     * Loads the token and locks its row until the transaction ends, so two simultaneous refreshes with the
     * same token cannot both succeed.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RefreshToken t join fetch t.user where t.tokenHash = :tokenHash")
    Optional<RefreshToken> findForUpdateByTokenHash(@Param("tokenHash") String tokenHash);

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * The organization a refresh token belongs to. Refresh and logout run this in system scope, because the
     * cookie is all they have; everything else then happens in that organization's scope.
     */
    @Query("select t.organizationId from RefreshToken t where t.tokenHash = :tokenHash")
    Optional<UUID> findOrganizationIdByTokenHash(@Param("tokenHash") String tokenHash);

    /** Revokes every token of a login session that is not revoked yet. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.updatedAt = :now, t.version = t.version + 1
            where t.familyId = :familyId and t.revokedAt is null""")
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);

    /** Revokes every token of every session of the user that is not revoked yet (the user was deactivated). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.updatedAt = :now, t.version = t.version + 1
            where t.user.id = :userId and t.revokedAt is null""")
    int revokeAllOfUser(@Param("userId") UUID userId, @Param("now") Instant now);
}
