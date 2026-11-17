package com.workix.organization.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationSettingsRepository extends JpaRepository<OrganizationSettings, UUID> {

    /** The current organization's settings (the organization filter leaves exactly its own row). */
    @Query("select s from OrganizationSettings s")
    Optional<OrganizationSettings> findCurrent();
}
