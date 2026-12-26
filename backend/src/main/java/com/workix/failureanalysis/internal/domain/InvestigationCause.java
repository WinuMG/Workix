package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.CauseStatus;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A possible cause on the fishbone diagram of an investigation (US-10.5), under one of the six headings. It is
 * POSSIBLE until someone checked it, then CONFIRMED or RULED_OUT. Causes are never deleted: ruling one out keeps the
 * record of what was looked at.
 */
@Entity
@Table(name = "investigation_cause")
public class InvestigationCause extends OrganizationOwnedEntity {

    @Column(name = "investigation_id", nullable = false, updatable = false)
    private UUID investigationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "heading", nullable = false, length = 20)
    private RootCauseCategory heading;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CauseStatus status = CauseStatus.POSSIBLE;

    @Column(name = "review_note", length = 1000)
    private String reviewNote;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected InvestigationCause() {
    }

    public InvestigationCause(UUID investigationId, RootCauseCategory heading, String description, UUID createdBy) {
        this.investigationId = Objects.requireNonNull(investigationId, "investigationId");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
        describe(heading, description);
    }

    /**
     * Corrects the wording or moves it to another heading. Only while it is POSSIBLE: a review was about the cause as
     * it was written, so a checked cause is taken back to POSSIBLE first.
     */
    public void change(RootCauseCategory heading, String description) {
        if (status != CauseStatus.POSSIBLE) {
            throw new InvalidStateTransitionException("cause", status, "change");
        }
        describe(heading, description);
    }

    /**
     * Records what checking the cause showed. POSSIBLE takes a review back, with its note: the cause is open again.
     *
     * @param note what the check showed; may be empty
     */
    public void review(CauseStatus outcome, String note, UUID by, Instant at) {
        status = Objects.requireNonNull(outcome, "outcome");
        if (outcome == CauseStatus.POSSIBLE) {
            reviewNote = null;
            reviewedAt = null;
            reviewedBy = null;
        } else {
            reviewNote = note == null || note.isBlank() ? null : note.trim();
            reviewedAt = Objects.requireNonNull(at, "at");
            reviewedBy = Objects.requireNonNull(by, "by");
        }
    }

    private void describe(RootCauseCategory newHeading, String newDescription) {
        if (newDescription == null || newDescription.isBlank()) {
            throw new IllegalArgumentException("A cause needs a description");
        }
        heading = Objects.requireNonNull(newHeading, "heading");
        description = newDescription.trim();
    }

    public UUID getInvestigationId() {
        return investigationId;
    }

    public RootCauseCategory getHeading() {
        return heading;
    }

    public String getDescription() {
        return description;
    }

    public CauseStatus getStatus() {
        return status;
    }

    public String getReviewNote() {
        return reviewNote;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public UUID getReviewedBy() {
        return reviewedBy;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
