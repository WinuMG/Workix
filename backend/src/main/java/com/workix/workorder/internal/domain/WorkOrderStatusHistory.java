package com.workix.workorder.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import com.workix.workorder.WorkOrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One entry of a work order's status history: a status change or a change of technicians (FR-04: every transition
 * is audited). Never changed once written.
 */
@Entity
@Table(name = "work_order_status_history")
public class WorkOrderStatusHistory extends OrganizationOwnedRecord {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "work_order_id", nullable = false, updatable = false)
    private WorkOrder workOrder;

    @Column(name = "sequence", nullable = false, updatable = false)
    private int sequence;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 20, updatable = false)
    private HistoryAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20, updatable = false)
    private WorkOrderStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20, updatable = false)
    private WorkOrderStatus toStatus;

    @Column(name = "reason", length = 500, updatable = false)
    private String reason;

    @Column(name = "changed_by", updatable = false)
    private UUID changedBy;

    @Column(name = "lead_technician_id", updatable = false)
    private UUID leadTechnicianId;

    @Column(name = "previous_lead_technician_id", updatable = false)
    private UUID previousLeadTechnicianId;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "helper_ids", nullable = false, updatable = false, columnDefinition = "uuid[]")
    private List<UUID> helperIds = new ArrayList<>();

    protected WorkOrderStatusHistory() {
    }

    WorkOrderStatusHistory(WorkOrder workOrder, int sequence, HistoryAction action, WorkOrderStatus fromStatus,
            WorkOrderStatus toStatus, String reason, UUID changedBy, UUID leadTechnicianId,
            UUID previousLeadTechnicianId, Collection<UUID> helperIds) {
        this.workOrder = Objects.requireNonNull(workOrder, "workOrder");
        this.sequence = sequence;
        this.action = Objects.requireNonNull(action, "action");
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus");
        this.reason = Text.blankToNull(reason);
        this.changedBy = changedBy;
        this.leadTechnicianId = leadTechnicianId;
        this.previousLeadTechnicianId = previousLeadTechnicianId;
        this.helperIds = new ArrayList<>(helperIds);
    }

    public int getSequence() {
        return sequence;
    }

    public HistoryAction getAction() {
        return action;
    }

    public WorkOrderStatus getFromStatus() {
        return fromStatus;
    }

    public WorkOrderStatus getToStatus() {
        return toStatus;
    }

    public String getReason() {
        return reason;
    }

    public UUID getChangedBy() {
        return changedBy;
    }

    public UUID getLeadTechnicianId() {
        return leadTechnicianId;
    }

    public UUID getPreviousLeadTechnicianId() {
        return previousLeadTechnicianId;
    }

    public List<UUID> getHelperIds() {
        return List.copyOf(helperIds);
    }
}
