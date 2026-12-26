package com.workix.organization.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The time an employee spent in a team or department (US-03.3). A membership is ended, never deleted or reopened:
 * coming back starts a new one, so the history is kept.
 */
@MappedSuperclass
public abstract class Membership extends OrganizationOwnedEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "joined_at", nullable = false, updatable = false)
    private Instant joinedAt;

    @Column(name = "added_by", updatable = false)
    private UUID addedBy;

    @Column(name = "left_at")
    private Instant leftAt;

    @Column(name = "removed_by")
    private UUID removedBy;

    protected Membership() {
    }

    protected Membership(UUID userId, Instant joinedAt, UUID addedBy) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.joinedAt = Objects.requireNonNull(joinedAt, "joinedAt");
        this.addedBy = addedBy;
    }

    /** @throws IllegalStateException when it already ended, because that would rewrite history */
    public void end(Instant at, UUID by) {
        if (leftAt != null) {
            throw new IllegalStateException("This membership already ended at " + leftAt);
        }
        // Clocks of two servers may differ a little; a membership never ends before it began.
        this.leftAt = at.isBefore(joinedAt) ? joinedAt : at;
        this.removedBy = by;
    }

    public boolean isCurrent() {
        return leftAt == null;
    }

    public UUID getUserId() {
        return userId;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public UUID getAddedBy() {
        return addedBy;
    }

    public Instant getLeftAt() {
        return leftAt;
    }

    public UUID getRemovedBy() {
        return removedBy;
    }
}
