package com.workix.organization.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationRepository extends JpaRepository<Organization, UUID> {

    /** The current organization's details (the organization filter leaves exactly its own row). */
    @Query("select o from Organization o")
    Optional<Organization> findCurrent();
}
