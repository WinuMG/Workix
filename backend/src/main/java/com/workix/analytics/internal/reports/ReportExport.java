package com.workix.analytics.internal.reports;

import com.workix.failureanalysis.CapaActionStatus;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A report file made in the background for one user (US-12.4). It keeps what was asked for, so it can be made after
 * the request is over. The file itself is in {@link ReportFileStore}.
 */
@Entity
@Table(name = "report_export")
class ReportExport extends OrganizationOwnedEntity {

    enum Status {
        /** Waiting or being made. */
        PENDING,
        READY,
        FAILED
    }

    @Column(name = "requested_by", nullable = false, updatable = false)
    private UUID requestedBy;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "report_type", nullable = false, length = 40, updatable = false)
    private ReportType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "format", nullable = false, length = 10, updatable = false)
    private ReportFormat format;

    @Column(name = "period_from", updatable = false)
    private LocalDate periodFrom;

    @Column(name = "period_to", updatable = false)
    private LocalDate periodTo;

    @Column(name = "equipment_id", updatable = false)
    private UUID equipmentId;

    @Column(name = "department_id", updatable = false)
    private UUID departmentId;

    @Column(name = "part_id", updatable = false)
    private UUID partId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_status", length = 20, updatable = false)
    private CapaActionStatus actionStatus;

    @Column(name = "summary", nullable = false, length = 500, updatable = false)
    private String summary;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "file_name", length = 200)
    private String fileName;

    @Column(name = "file_size")
    private Long fileSize;

    @Column(name = "row_count")
    private Long rowCount;

    protected ReportExport() {
    }

    ReportExport(ReportRequest request, ReportFormat format, UUID requestedBy, Instant requestedAt) {
        ReportParameters parameters = request.parameters();
        this.requestedBy = requestedBy;
        this.requestedAt = requestedAt;
        this.type = request.type();
        this.format = format;
        this.periodFrom = parameters.from();
        this.periodTo = parameters.to();
        this.equipmentId = parameters.equipmentId();
        this.departmentId = parameters.departmentId();
        this.partId = parameters.partId();
        this.actionStatus = parameters.status();
        this.summary = request.summary();
    }

    ReportRequest request() {
        return new ReportRequest(type, new ReportParameters(periodFrom, periodTo, equipmentId, departmentId, partId,
                actionStatus), summary);
    }

    void ready(ReportFile file, Instant now, Duration retention) {
        finish(Status.READY, now, retention);
        this.fileName = file.name();
        this.fileSize = file.size();
        this.rowCount = file.rows();
    }

    void failed(Instant now, Duration retention) {
        finish(Status.FAILED, now, retention);
    }

    private void finish(Status outcome, Instant now, Duration retention) {
        if (status != Status.PENDING) {
            throw new IllegalStateException("Report export " + getId() + " is already " + status);
        }
        this.status = outcome;
        this.finishedAt = now;
        this.expiresAt = now.plus(retention);
    }

    boolean isPending() {
        return status == Status.PENDING;
    }

    boolean isReady() {
        return status == Status.READY;
    }

    UUID getRequestedBy() {
        return requestedBy;
    }

    Instant getRequestedAt() {
        return requestedAt;
    }

    ReportType getType() {
        return type;
    }

    ReportFormat getFormat() {
        return format;
    }

    String getSummary() {
        return summary;
    }

    Status getStatus() {
        return status;
    }

    Instant getFinishedAt() {
        return finishedAt;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    String getFileName() {
        return fileName;
    }

    Long getFileSize() {
        return fileSize;
    }

    Long getRowCount() {
        return rowCount;
    }
}
