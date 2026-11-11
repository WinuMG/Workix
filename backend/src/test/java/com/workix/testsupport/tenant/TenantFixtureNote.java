package com.workix.testsupport.tenant;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.util.UUID;

/** Test-only append-only organization-owned record (table {@code test_tenant_note}). */
@Entity
@Immutable
@Table(name = "test_tenant_note")
public class TenantFixtureNote extends OrganizationOwnedRecord {

    @Column(name = "message", nullable = false, length = 100)
    private String message;

    protected TenantFixtureNote() {
    }

    public TenantFixtureNote(String message) {
        this.message = message;
    }

    public TenantFixtureNote(UUID organizationId, String message) {
        super(organizationId);
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
