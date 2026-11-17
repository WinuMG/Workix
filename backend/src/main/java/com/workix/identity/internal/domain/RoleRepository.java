package com.workix.identity.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByCode(String code);

    boolean existsByCode(String code);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    /** How many users (active or not) hold the role. */
    @Query("select count(u) from UserAccount u join u.roles r where r.id = :roleId")
    long countUsers(@Param("roleId") UUID roleId);

    /** {@code [roleId, userCount]} for the given roles; roles without users are missing from the result. */
    @Query("select r.id, count(u) from UserAccount u join u.roles r where r.id in :roleIds group by r.id")
    List<Object[]> countUsersByRole(@Param("roleIds") Collection<UUID> roleIds);
}
