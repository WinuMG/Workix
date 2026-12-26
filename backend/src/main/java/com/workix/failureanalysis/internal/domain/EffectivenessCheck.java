package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.EffectivenessOutcome;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Whether one completion of an investigation solved the problem (US-10.6). An investigation that is reopened and
 * completed again is checked again: {@code round} is its reopened count, so each completion has one result.
 */
@Entity
@Table(name = "investigation_effectiveness_check")
public class EffectivenessCheck extends OrganizationOwnedRecord {

    @Column(name = "investigation_id", nullable = false, updatable = false)
    private UUID investigationId;

    @Column(name = "round", nullable = false, updatable = false)
    private int round;

    @Column(name = "completed_at", nullable = false, updatable = false)
    private Instant completedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20, updatable = false)
    private EffectivenessOutcome outcome;

    @Column(name = "failure_report_id", updatable = false)
    private UUID failureReportId;

    protected EffectivenessCheck() {
    }

    private EffectivenessCheck(Investigation investigation, EffectivenessOutcome outcome, UUID failureReportId) {
        if (investigation.getStatus() != InvestigationStatus.COMPLETED) {
            throw new IllegalArgumentException("Only a completed investigation can be checked");
        }
        this.investigationId = investigation.getId();
        this.round = investigation.getReopenedCount();
        this.completedAt = investigation.getCompletedAt();
        this.outcome = outcome;
        this.failureReportId = failureReportId;
    }

    public static EffectivenessCheck passed(Investigation investigation) {
        return new EffectivenessCheck(investigation, EffectivenessOutcome.EFFECTIVE, null);
    }

    /** @param failure the first similar failure after the completion; call before reopening the investigation */
    public static EffectivenessCheck recurred(Investigation investigation, FailureReport failure) {
        return new EffectivenessCheck(investigation, EffectivenessOutcome.RECURRED, failure.getId());
    }

    public UUID getInvestigationId() {
        return investigationId;
    }

    public int getRound() {
        return round;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public EffectivenessOutcome getOutcome() {
        return outcome;
    }

    public UUID getFailureReportId() {
        return failureReportId;
    }
}
