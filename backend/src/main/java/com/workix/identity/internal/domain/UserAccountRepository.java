package com.workix.identity.internal.domain;

import com.workix.identity.Permission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID>, JpaSpecificationExecutor<UserAccount> {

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

    /** Active users who hold the permission through at least one of their roles. */
    @Query("select count(distinct u) from UserAccount u join u.roles r join r.permissions p "
            + "where u.enabled = true and p = :permission")
    long countActiveWithPermission(@Param("permission") Permission permission);

    /** The users with these ids, with their roles loaded in the same query. */
    @Query("select distinct u from UserAccount u left join fetch u.roles where u.id in :ids")
    List<UserAccount> findAllWithRolesById(@Param("ids") Collection<UUID> ids);

    /** Every user by name, with their roles loaded in the same query. */
    @Query("select distinct u from UserAccount u left join fetch u.roles order by u.fullName, u.email")
    List<UserAccount> findAllWithRoles();

    /** Active users who hold the permission through at least one of their roles, by name, with their roles. */
    @Query("select distinct u from UserAccount u left join fetch u.roles where u.enabled = true and u.id in "
            + "(select holder.id from UserAccount holder join holder.roles r join r.permissions p "
            + "where p = :permission) order by u.fullName, u.email")
    List<UserAccount> findActiveWithPermission(@Param("permission") Permission permission);
}
