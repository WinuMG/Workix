package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.CapaActionStatus;
import com.workix.failureanalysis.CapaActionType;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * A corrective or preventive action of an investigation (CAPA, US-10.4): what is to be done, by whom and by when.
 * OPEN, IN_PROGRESS, DONE (the owner says so), VERIFIED (a maintenance manager checked that it worked). An action that
 * did not work goes back to OPEN.
 */
@Entity
@Table(name = "capa_action")
public class CapaAction extends OrganizationOwnedEntity {

    @Column(name = "investigation_id", nullable = false, updatable = false)
    private UUID investigationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private CapaActionType type;

    @Column(name = "description", nullable = false, length = 1000)
    private String description;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CapaActionStatus status = CapaActionStatus.OPEN;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "done_at")
    private Instant doneAt;

    @Column(name = "done_by")
    private UUID doneBy;

    @Column(name = "done_note", length = 1000)
    private String doneNote;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "verified_by")
    private UUID verifiedBy;

    @Column(name = "verification_note", length = 1000)
    private String verificationNote;

    @Column(name = "ineffective_count", nullable = false)
    private int ineffectiveCount;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected CapaAction() {
    }

    public CapaAction(UUID investigationId, Plan plan, UUID createdBy) {
        this.investigationId = Objects.requireNonNull(investigationId, "investigationId");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
        replan(plan);
    }

    /** Changes what is to be done, by whom and by when; a verified action is final. */
    public void replan(Plan plan) {
        if (status == CapaActionStatus.VERIFIED) {
            throw new InvalidStateTransitionException("action", status, "change");
        }
        type = plan.type();
        description = plan.description();
        ownerId = plan.ownerId();
        dueDate = plan.dueDate();
    }

    public void start(Instant at) {
        if (status != CapaActionStatus.OPEN) {
            throw new InvalidStateTransitionException("action", status, "start");
        }
        status = CapaActionStatus.IN_PROGRESS;
        startedAt = Objects.requireNonNull(at, "at");
    }

    /** The owner finished it; a maintenance manager still verifies that it worked. */
    public void done(String note, UUID by, Instant at) {
        if (status != CapaActionStatus.OPEN && status != CapaActionStatus.IN_PROGRESS) {
            throw new InvalidStateTransitionException("action", status, "mark as done");
        }
        if (startedAt == null) {
            startedAt = at;
        }
        status = CapaActionStatus.DONE;
        doneAt = Objects.requireNonNull(at, "at");
        doneBy = Objects.requireNonNull(by, "by");
        doneNote = blankToNull(note);
    }

    /**
     * Records whether the action worked. Effective: VERIFIED. Not effective: OPEN again, to be done differently.
     */
    public void verify(boolean effective, String note, UUID by, Instant at) {
        if (status != CapaActionStatus.DONE) {
            throw new InvalidStateTransitionException("action", status, "verify");
        }
        verificationNote = blankToNull(note);
        if (effective) {
            status = CapaActionStatus.VERIFIED;
            verifiedAt = Objects.requireNonNull(at, "at");
            verifiedBy = Objects.requireNonNull(by, "by");
        } else {
            status = CapaActionStatus.OPEN;
            startedAt = null;
            doneAt = null;
            doneBy = null;
            ineffectiveCount++;
        }
    }

    /** Past its due date and not done. */
    public boolean isOverdue(LocalDate today) {
        return !status.isDone() && dueDate.isBefore(today);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public UUID getInvestigationId() {
        return investigationId;
    }

    public CapaActionType getType() {
        return type;
    }

    public String getDescription() {
        return description;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public CapaActionStatus getStatus() {
        return status;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getDoneAt() {
        return doneAt;
    }

    public UUID getDoneBy() {
        return doneBy;
    }

    public String getDoneNote() {
        return doneNote;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }

    public UUID getVerifiedBy() {
        return verifiedBy;
    }

    public String getVerificationNote() {
        return verificationNote;
    }

    public int getIneffectiveCount() {
        return ineffectiveCount;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    /** What is to be done, by whom and by when. */
    public record Plan(CapaActionType type, String description, UUID ownerId, LocalDate dueDate) {

        public Plan {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(ownerId, "ownerId");
            Objects.requireNonNull(dueDate, "dueDate");
            if (description == null || description.isBlank()) {
                throw new IllegalArgumentException("An action needs a description");
            }
            description = description.trim();
        }
    }
}
