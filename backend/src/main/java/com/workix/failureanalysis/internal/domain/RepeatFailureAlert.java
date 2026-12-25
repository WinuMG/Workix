package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.FailureCategory;
import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/** A repeat failure that was found (US-10.1): the evidence behind a repeat-failure investigation. Never changed. */
@Entity
@Table(name = "repeat_failure_alert")
public class RepeatFailureAlert extends OrganizationOwnedRecord {

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private UUID equipmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 20, updatable = false)
    private FailureCategory category;

    @Column(name = "failure_report_id", nullable = false, updatable = false)
    private UUID failureReportId;

    @Column(name = "investigation_id", nullable = false, updatable = false)
    private UUID investigationId;

    @Column(name = "failure_count", nullable = false, updatable = false)
    private int failureCount;

    @Column(name = "threshold", nullable = false, updatable = false)
    private int threshold;

    @Column(name = "window_days", nullable = false, updatable = false)
    private int windowDays;

    protected RepeatFailureAlert() {
    }

    public RepeatFailureAlert(FailureReport report, Investigation investigation, int failureCount, int threshold,
            int windowDays) {
        this.equipmentId = report.getEquipmentId();
        this.category = report.getCategory();
        this.failureReportId = Objects.requireNonNull(report.getId(), "report must be saved");
        this.investigationId = Objects.requireNonNull(investigation.getId(), "investigation must be saved");
        this.failureCount = failureCount;
        this.threshold = threshold;
        this.windowDays = windowDays;
    }

    public UUID getEquipmentId() {
        return equipmentId;
    }

    public FailureCategory getCategory() {
        return category;
    }

    public UUID getFailureReportId() {
        return failureReportId;
    }

    public UUID getInvestigationId() {
        return investigationId;
    }

    public int getFailureCount() {
        return failureCount;
    }

    public int getThreshold() {
        return threshold;
    }

    public int getWindowDays() {
        return windowDays;
    }
}
