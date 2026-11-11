package com.workix.shared.tenant;

import com.workix.shared.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import org.hibernate.annotations.TenantId;

import java.util.Objects;
import java.util.UUID;

/**
 * Base class for append-only records (history, movements, assessments) that belong to one organization. Same
 * organization handling as {@link OrganizationOwnedEntity}.
 * <p>
 * Expected columns (in addition to {@link BaseEntity}'s): {@code organization_id uuid NOT NULL}, with every index
 * and unique constraint starting with {@code organization_id}.
 */
@MappedSuperclass
public abstract class OrganizationOwnedRecord extends BaseEntity {

    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** The organization is taken from {@link TenantContext} when the record is saved. */
    protected OrganizationOwnedRecord() {
    }

    /**
     * Sets the organization up front. It must be the current scope's organization (checked on save): pass it from
     * the logged-in user or the event, never from request input.
     */
    protected OrganizationOwnedRecord(UUID organizationId) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
    }

    /** The owning organization; {@code null} for a new record created without one until it is saved. */
    public UUID getOrganizationId() {
        return organizationId;
    }

    @PrePersist
    @PreUpdate
    @PreRemove
    void checkOrganizationScope() {
        TenantContext.checkWriteAllowed(organizationId, this);
    }
}
