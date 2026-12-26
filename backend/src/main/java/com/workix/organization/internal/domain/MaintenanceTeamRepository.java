package com.workix.organization.internal.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface MaintenanceTeamRepository
        extends JpaRepository<MaintenanceTeam, UUID>, JpaSpecificationExecutor<MaintenanceTeam> {

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    /** Loads and locks a team, so its members are changed one request at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from MaintenanceTeam t where t.id = :id")
    Optional<MaintenanceTeam> findLockedById(@Param("id") UUID id);
}
