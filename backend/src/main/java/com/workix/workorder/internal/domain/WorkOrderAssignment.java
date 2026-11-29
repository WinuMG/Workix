package com.workix.workorder.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedRecord;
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

/**
 * A technician on a work order, as lead or helper. Never deleted: taking someone off the order only sets
 * {@code releasedAt}, so the rows also tell who was on the order and when.
 */
@Entity
@Table(name = "work_order_assignment")
public class WorkOrderAssignment extends OrganizationOwnedRecord {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "work_order_id", nullable = false, updatable = false)
    private WorkOrder workOrder;

    @Column(name = "technician_id", nullable = false, updatable = false)
    private UUID technicianId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 10, updatable = false)
    private AssignmentRole role;

    @Column(name = "assigned_by", updatable = false)
    private UUID assignedBy;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Column(name = "released_by")
    private UUID releasedBy;

    protected WorkOrderAssignment() {
    }

    WorkOrderAssignment(WorkOrder workOrder, UUID technicianId, AssignmentRole role, UUID assignedBy) {
        this.workOrder = Objects.requireNonNull(workOrder, "workOrder");
        this.technicianId = Objects.requireNonNull(technicianId, "technicianId");
        this.role = Objects.requireNonNull(role, "role");
        this.assignedBy = assignedBy;
    }

    void release(UUID by, Instant at) {
        releasedAt = Objects.requireNonNull(at, "at");
        releasedBy = by;
    }

    public boolean isActive() {
        return releasedAt == null;
    }

    public UUID getTechnicianId() {
        return technicianId;
    }

    public AssignmentRole getRole() {
        return role;
    }

    public UUID getAssignedBy() {
        return assignedBy;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }

    public UUID getReleasedBy() {
        return releasedBy;
    }
}
