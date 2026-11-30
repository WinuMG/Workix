package com.workix.workorder.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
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
 * One line of a work order's checklist (FR-04). The result is recorded while the work is done (US-05.2); until then
 * only the description is set.
 */
@Entity
@Table(name = "work_order_task")
public class WorkOrderTask extends OrganizationOwnedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "work_order_id", nullable = false, updatable = false)
    private WorkOrder workOrder;

    @Column(name = "position", nullable = false)
    private int position;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    /** Empty until the task was checked (US-05.2). */
    @Enumerated(EnumType.STRING)
    @Column(name = "result", length = 20)
    private TaskResult result;

    @Column(name = "result_note", length = 500)
    private String resultNote;

    @Column(name = "completed_by")
    private UUID completedBy;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected WorkOrderTask() {
    }

    WorkOrderTask(WorkOrder workOrder, int position, String description) {
        this.workOrder = Objects.requireNonNull(workOrder, "workOrder");
        this.position = position;
        this.description = Objects.requireNonNull(description, "description");
    }

    /** Records (or changes) the result. The caller checks that a NOT_DONE result has a note. */
    void record(TaskResult result, String note, UUID by, Instant at) {
        this.result = Objects.requireNonNull(result, "result");
        this.resultNote = Text.blankToNull(note);
        this.completedBy = by;
        this.completedAt = Objects.requireNonNull(at, "at");
    }

    public boolean hasResult() {
        return result != null;
    }

    public int getPosition() {
        return position;
    }

    public String getDescription() {
        return description;
    }

    public TaskResult getResult() {
        return result;
    }

    public String getResultNote() {
        return resultNote;
    }

    public UUID getCompletedBy() {
        return completedBy;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
