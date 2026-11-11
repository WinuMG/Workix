package com.workix.testsupport.tenant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Every kind of query the organization filter must cover. */
public interface TenantFixtureRecordRepository extends JpaRepository<TenantFixtureRecord, UUID> {

    List<TenantFixtureRecord> findByName(String name);

    @Query("select r from TenantFixtureRecord r where r.name like concat(:prefix, '%')")
    List<TenantFixtureRecord> findByNamePrefix(@Param("prefix") String prefix);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update TenantFixtureRecord r set r.name = :name where r.id = :id")
    int renameBulk(@Param("id") UUID id, @Param("name") String name);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from TenantFixtureRecord r where r.id = :id")
    int deleteBulk(@Param("id") UUID id);
}
