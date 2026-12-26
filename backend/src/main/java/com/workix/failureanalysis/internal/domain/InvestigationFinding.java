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

/** Something the investigator found (US-10.2). Never changed once written. */
@Entity
@Table(name = "investigation_finding")
public class InvestigationFinding extends OrganizationOwnedRecord {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "investigation_id", nullable = false, updatable = false)
    private Investigation investigation;

    @Column(name = "text", nullable = false, length = 2000, updatable = false)
    private String text;

    @Column(name = "author_id", nullable = false, updatable = false)
    private UUID authorId;

    protected InvestigationFinding() {
    }

    InvestigationFinding(Investigation investigation, UUID authorId, String text) {
        this.investigation = Objects.requireNonNull(investigation, "investigation");
        this.authorId = Objects.requireNonNull(authorId, "authorId");
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("A finding needs text");
        }
        this.text = text.trim();
    }

    public String getText() {
        return text;
    }

    public UUID getAuthorId() {
        return authorId;
    }
}
