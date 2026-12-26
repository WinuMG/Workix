package com.workix.organization.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One period of an employee in a maintenance team. An employee can be in several teams at the same time. */
@Entity
@Table(name = "team_member")
public class TeamMember extends Membership {

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    protected TeamMember() {
    }

    public TeamMember(UUID teamId, UUID userId, Instant joinedAt, UUID addedBy) {
        super(userId, joinedAt, addedBy);
        this.teamId = Objects.requireNonNull(teamId, "teamId");
    }

    public UUID getTeamId() {
        return teamId;
    }
}
