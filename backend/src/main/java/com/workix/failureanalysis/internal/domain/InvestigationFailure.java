package com.workix.failureanalysis.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/** A failure report covered by an investigation; it cannot close until the investigation is complete. */
@Entity
@Table(name = "investigation_failure")
public class InvestigationFailure extends OrganizationOwnedRecord {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "investigation_id", nullable = false, updatable = false)
    private Investigation investigation;

    @Column(name = "failure_report_id", nullable = false, updatable = false)
    private UUID failureReportId;

    protected InvestigationFailure() {
    }

    InvestigationFailure(Investigation investigation, UUID failureReportId) {
        this.investigation = Objects.requireNonNull(investigation, "investigation");
        this.failureReportId = Objects.requireNonNull(failureReportId, "failureReportId");
    }

    public Investigation getInvestigation() {
        return investigation;
    }

    public UUID getFailureReportId() {
        return failureReportId;
    }
}
