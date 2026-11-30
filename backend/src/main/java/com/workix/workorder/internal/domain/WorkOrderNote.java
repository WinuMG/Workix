package com.workix.workorder.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/** A progress note written while the work is done (US-05.2). Never changed once written. */
@Entity
@Table(name = "work_order_note")
public class WorkOrderNote extends OrganizationOwnedRecord {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "work_order_id", nullable = false, updatable = false)
    private WorkOrder workOrder;

    @Column(name = "author_id", nullable = false, updatable = false)
    private UUID authorId;

    @Column(name = "text", nullable = false, length = 2000, updatable = false)
    private String text;

    protected WorkOrderNote() {
    }

    WorkOrderNote(WorkOrder workOrder, UUID authorId, String text) {
        this.workOrder = Objects.requireNonNull(workOrder, "workOrder");
        this.authorId = Objects.requireNonNull(authorId, "authorId");
        this.text = Objects.requireNonNull(Text.blankToNull(text), "text");
    }

    public UUID getAuthorId() {
        return authorId;
    }

    public String getText() {
        return text;
    }
}
