package com.workix.recommendation.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.Objects;

/** The rules ran for the organization on this day of its calendar (US-13.1). */
@Entity
@Table(name = "recommendation_run")
public class RecommendationRun extends OrganizationOwnedRecord {

    @Column(name = "run_on", nullable = false, updatable = false)
    private LocalDate runOn;

    protected RecommendationRun() {
    }

    public RecommendationRun(LocalDate runOn) {
        this.runOn = Objects.requireNonNull(runOn, "runOn");
    }

    public LocalDate getRunOn() {
        return runOn;
    }
}
