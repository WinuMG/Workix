package com.workix.workorder.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** Hours one technician worked on a work order on one day (FR-04: labor hours per technician). */
@Entity
@Table(name = "work_order_labor")
public class WorkOrderLabor extends OrganizationOwnedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "work_order_id", nullable = false, updatable = false)
    private WorkOrder workOrder;

    @Column(name = "technician_id", nullable = false, updatable = false)
    private UUID technicianId;

    @Column(name = "work_date", nullable = false, updatable = false)
    private LocalDate workDate;

    @Column(name = "hours", nullable = false, precision = 5, scale = 2, updatable = false)
    private BigDecimal hours;

    @Column(name = "notes", length = 1000, updatable = false)
    private String notes;

    @Column(name = "recorded_by", nullable = false, updatable = false)
    private UUID recordedBy;

    protected WorkOrderLabor() {
    }

    WorkOrderLabor(WorkOrder workOrder, UUID technicianId, LocalDate workDate, BigDecimal hours, String notes,
            UUID recordedBy) {
        this.workOrder = Objects.requireNonNull(workOrder, "workOrder");
        this.technicianId = Objects.requireNonNull(technicianId, "technicianId");
        this.workDate = Objects.requireNonNull(workDate, "workDate");
        this.hours = Objects.requireNonNull(hours, "hours");
        this.notes = Text.blankToNull(notes);
        this.recordedBy = Objects.requireNonNull(recordedBy, "recordedBy");
    }

    public UUID getTechnicianId() {
        return technicianId;
    }

    public LocalDate getWorkDate() {
        return workDate;
    }

    public BigDecimal getHours() {
        return hours;
    }

    public String getNotes() {
        return notes;
    }

    public UUID getRecordedBy() {
        return recordedBy;
    }
}
