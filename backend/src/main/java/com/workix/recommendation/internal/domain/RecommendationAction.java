package com.workix.recommendation.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A work order, investigation or purchase request an accepted recommendation led to (US-13.2, US-13.3). */
@Entity
@Table(name = "recommendation_action")
public class RecommendationAction extends OrganizationOwnedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recommendation_id", nullable = false, updatable = false)
    private Recommendation recommendation;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private ActionType type;

    @Column(name = "target_id", nullable = false, updatable = false)
    private UUID targetId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ActionStatus status = ActionStatus.OPEN;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected RecommendationAction() {
    }

    RecommendationAction(Recommendation recommendation, Work work) {
        this.recommendation = Objects.requireNonNull(recommendation, "recommendation");
        this.type = work.type();
        this.targetId = work.targetId();
    }

    /** The work order, investigation or purchase request something led to. */
    public record Work(ActionType type, UUID targetId) {

        public Work {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(targetId, "targetId");
        }
    }

    void finish(ActionStatus result, Instant at) {
        if (status == ActionStatus.OPEN && result != ActionStatus.OPEN) {
            status = result;
            finishedAt = Objects.requireNonNull(at, "at");
        }
    }

    public ActionType getType() {
        return type;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public ActionStatus getStatus() {
        return status;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
