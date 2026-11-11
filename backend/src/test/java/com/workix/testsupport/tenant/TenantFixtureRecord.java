package com.workix.testsupport.tenant;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/** Test-only organization-owned record (table {@code test_tenant_record}). */
@Entity
@Table(name = "test_tenant_record")
public class TenantFixtureRecord extends OrganizationOwnedEntity {

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "status", nullable = false, length = 20)
    private String status = "ACTIVE";

    protected TenantFixtureRecord() {
    }

    public TenantFixtureRecord(String name) {
        this.name = name;
    }

    /** With an explicit organization, to test that a mismatch with the current scope is rejected. */
    public TenantFixtureRecord(UUID organizationId, String name) {
        super(organizationId);
        this.name = name;
    }

    public void rename(String name) {
        this.name = name;
    }

    public void archive() {
        status = "ARCHIVED";
    }

    public String getName() {
        return name;
    }

    public String getStatus() {
        return status;
    }
}
