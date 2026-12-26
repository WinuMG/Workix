package com.workix.failureanalysis.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.Objects;

/** One step of an investigation's 5 Whys chain (US-10.3); the chain is replaced as a whole, never edited. */
@Entity
@Table(name = "investigation_why")
public class InvestigationWhy extends OrganizationOwnedRecord {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "investigation_id", nullable = false, updatable = false)
    private Investigation investigation;

    @Column(name = "position", nullable = false, updatable = false)
    private short position;

    @Column(name = "question", nullable = false, length = 500, updatable = false)
    private String question;

    @Column(name = "answer", nullable = false, length = 1000, updatable = false)
    private String answer;

    @Column(name = "root_cause", nullable = false, updatable = false)
    private boolean rootCause;

    protected InvestigationWhy() {
    }

    InvestigationWhy(Investigation investigation, int position, String question, String answer, boolean rootCause) {
        this.investigation = Objects.requireNonNull(investigation, "investigation");
        this.position = (short) position;
        this.question = Objects.requireNonNull(question, "question");
        this.answer = Objects.requireNonNull(answer, "answer");
        this.rootCause = rootCause;
    }

    /** 1 for the first why. */
    public int getPosition() {
        return position;
    }

    public String getQuestion() {
        return question;
    }

    public String getAnswer() {
        return answer;
    }

    public boolean isRootCause() {
        return rootCause;
    }
}
