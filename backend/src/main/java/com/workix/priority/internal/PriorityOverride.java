package com.workix.priority.internal;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import com.workix.workorder.WorkOrderPriority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * A maintenance manager's override of a work order's calculated priority, or its removal (US-07.2). Never changed: the
 * latest row of an order says whether an override applies.
 */
@Entity
@Table(name = "priority_override")
class PriorityOverride extends OrganizationOwnedRecord {

    @Column(name = "work_order_id", nullable = false, updatable = false)
    private UUID workOrderId;

    /** The calculation the manager saw when overriding. */
    @Column(name = "assessment_id", nullable = false, updatable = false)
    private UUID assessmentId;

    /** {@code null} for a removal. */
    @Enumerated(EnumType.STRING)
    @Column(name = "priority", length = 10, updatable = false)
    private WorkOrderPriority priority;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_priority", nullable = false, length = 10, updatable = false)
    private WorkOrderPriority previousPriority;

    @Column(name = "reason", length = 500, updatable = false)
    private String reason;

    @Column(name = "overridden_by", nullable = false, updatable = false)
    private UUID overriddenBy;

    protected PriorityOverride() {
    }

    private PriorityOverride(UUID workOrderId, UUID assessmentId, WorkOrderPriority priority,
            WorkOrderPriority previousPriority, String reason, UUID overriddenBy) {
        this.workOrderId = Objects.requireNonNull(workOrderId, "workOrderId");
        this.assessmentId = Objects.requireNonNull(assessmentId, "assessmentId");
        this.priority = priority;
        this.previousPriority = Objects.requireNonNull(previousPriority, "previousPriority");
        this.reason = reason;
        this.overriddenBy = Objects.requireNonNull(overriddenBy, "overriddenBy");
    }

    /** @param reason required: an override always says why */
    static PriorityOverride set(UUID workOrderId, UUID assessmentId, WorkOrderPriority priority,
            WorkOrderPriority previousPriority, String reason, UUID overriddenBy) {
        Objects.requireNonNull(priority, "priority");
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("An override needs a reason");
        }
        return new PriorityOverride(workOrderId, assessmentId, priority, previousPriority, reason.strip(),
                overriddenBy);
    }

    /** @param reason optional */
    static PriorityOverride removed(UUID workOrderId, UUID assessmentId, WorkOrderPriority previousPriority,
            String reason, UUID overriddenBy) {
        String clean = reason == null || reason.isBlank() ? null : reason.strip();
        return new PriorityOverride(workOrderId, assessmentId, null, previousPriority, clean, overriddenBy);
    }

    /** Whether this row sets an override (rather than removing one). */
    boolean isActive() {
        return priority != null;
    }

    UUID getWorkOrderId() {
        return workOrderId;
    }

    UUID getAssessmentId() {
        return assessmentId;
    }

    WorkOrderPriority getPriority() {
        return priority;
    }

    WorkOrderPriority getPreviousPriority() {
        return previousPriority;
    }

    String getReason() {
        return reason;
    }

    UUID getOverriddenBy() {
        return overriddenBy;
    }
}
