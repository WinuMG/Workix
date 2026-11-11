package com.workix.shared.tenant;

import com.workix.shared.domain.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import org.hibernate.annotations.TenantId;

import java.util.Objects;
import java.util.UUID;

/**
 * Base class for edited records that belong to one organization (specification 8.4, NFR-02).
 * <p>
 * {@code organization_id} is Hibernate's tenant id: Hibernate fills it on insert from {@link TenantContext} and
 * adds {@code organization_id = <current organization>} to every query and load of the entity, so another
 * organization's rows are simply not found (the API then answers 404). It never changes after insert.
 * <p>
 * Writes are also checked here: inserting, updating or deleting outside an organization scope, in system scope,
 * or for another organization throws {@link IllegalStateException}.
 * <p>
 * Expected columns (in addition to {@link VersionedEntity}'s): {@code organization_id uuid NOT NULL}, with every
 * index and unique constraint starting with {@code organization_id}.
 *
 * @see OrganizationOwnedRecord for append-only records
 */
@MappedSuperclass
public abstract class OrganizationOwnedEntity extends VersionedEntity {

    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** The organization is taken from {@link TenantContext} when the record is saved. */
    protected OrganizationOwnedEntity() {
    }

    /**
     * Sets the organization up front, for code that needs it before saving. It must be the current scope's
     * organization (checked on save): pass it from the logged-in user or the event, never from request input.
     */
    protected OrganizationOwnedEntity(UUID organizationId) {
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
