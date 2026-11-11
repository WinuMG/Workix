package com.workix.testsupport.tenant;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TenantFixtureNoteRepository extends JpaRepository<TenantFixtureNote, UUID> {
}
