package com.workix.shared.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.Hibernate;
import org.hibernate.annotations.UuidGenerator;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.UUID;

/**
 * Base class for every database record.
 * <ul>
 *   <li>{@code id}: time-ordered UUIDv7 primary key, assigned by Hibernate when the entity is persisted.</li>
 *   <li>{@code created_at}: UTC instant ({@code timestamptz}) set once on insert from the application clock.</li>
 * </ul>
 * Records that are never edited (append-only history such as stock movements, status history or priority
 * assessments) extend this class directly. Records that are edited extend {@link VersionedEntity}.
 * <p>
 * Expected columns: {@code id uuid PRIMARY KEY, created_at timestamptz NOT NULL}.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseEntity {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BaseEntity() {
    }

    public UUID getId() {
        return id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Identity is the primary key. Entities that are not yet persisted (no id) are only equal to themselves.
     * {@link Hibernate#getClass} keeps equality correct when one side is a lazy-loading proxy.
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || Hibernate.getClass(this) != Hibernate.getClass(other)) {
            return false;
        }
        UUID thisId = getId();
        return thisId != null && thisId.equals(((BaseEntity) other).getId());
    }

    /**
     * Constant per entity class so the hash code does not change when the id is assigned on persist
     * (keeps entities usable in hash-based collections before and after saving).
     */
    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }

    @Override
    public String toString() {
        return Hibernate.getClass(this).getSimpleName() + "[id=" + getId() + "]";
    }
}
