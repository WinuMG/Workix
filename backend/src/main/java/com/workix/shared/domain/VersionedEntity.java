package com.workix.shared.domain;

import com.workix.shared.error.StaleVersionException;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import org.springframework.data.annotation.LastModifiedDate;

import java.time.Instant;
import java.util.Objects;

/**
 * Base class for records that are edited after creation.
 * <p>
 * Adds {@code updated_at} (UTC, refreshed on every update) and an optimistic-locking {@code version}.
 * Two levels of protection against lost updates:
 * <ol>
 *   <li>Concurrent transactions: Hibernate checks {@code version} on flush; the loser gets an
 *       {@code OptimisticLockingFailureException}, returned to the client as 409 {@code STALE_VERSION}.</li>
 *   <li>Stale client data: an update request carries the version the client last read, and the service
 *       calls {@link #checkVersion(long)} before changing anything, which also returns 409.</li>
 * </ol>
 * Expected columns (in addition to {@link BaseEntity}'s):
 * {@code updated_at timestamptz NOT NULL, version bigint NOT NULL DEFAULT 0}.
 */
@MappedSuperclass
public abstract class VersionedEntity extends BaseEntity {

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected VersionedEntity() {
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Current optimistic-lock version; {@code null} until the entity is first persisted.
     */
    public Long getVersion() {
        return version;
    }

    /**
     * Rejects an edit that was based on an older copy of this record.
     *
     * @param expectedVersion the version the client read before editing
     * @throws StaleVersionException if the record has changed since then
     */
    public void checkVersion(long expectedVersion) {
        if (!Objects.equals(version, expectedVersion)) {
            throw new StaleVersionException(getClass().getSimpleName(), getId());
        }
    }
}
