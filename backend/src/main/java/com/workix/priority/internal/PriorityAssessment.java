package com.workix.priority.internal;

import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityCalculation.Contributions;
import com.workix.priority.PriorityFactors;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.shared.tenant.OrganizationOwnedRecord;
import com.workix.workorder.WorkOrderPriority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** One stored priority calculation of a work order: inputs, weights, contributions and result. Never changed. */
@Entity
@Table(name = "priority_assessment")
class PriorityAssessment extends OrganizationOwnedRecord {

    @Column(name = "work_order_id", nullable = false, updatable = false)
    private UUID workOrderId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "weight_set_id", nullable = false, updatable = false)
    private PriorityWeightSet weightSet;

    @Enumerated(EnumType.STRING)
    @Column(name = "cause", nullable = false, length = 30, updatable = false)
    private AssessmentCause cause;

    @Column(name = "rating_criticality", nullable = false, updatable = false)
    private short ratingCriticality;

    @Column(name = "rating_severity", nullable = false, updatable = false)
    private short ratingSeverity;

    @Column(name = "rating_impact", nullable = false, updatable = false)
    private short ratingImpact;

    @Column(name = "rating_safety", nullable = false, updatable = false)
    private short ratingSafety;

    @Column(name = "rating_urgency", nullable = false, updatable = false)
    private short ratingUrgency;

    @Column(name = "contribution_criticality", nullable = false, precision = 4, scale = 2, updatable = false)
    private BigDecimal contributionCriticality;

    @Column(name = "contribution_severity", nullable = false, precision = 4, scale = 2, updatable = false)
    private BigDecimal contributionSeverity;

    @Column(name = "contribution_impact", nullable = false, precision = 4, scale = 2, updatable = false)
    private BigDecimal contributionImpact;

    @Column(name = "contribution_safety", nullable = false, precision = 4, scale = 2, updatable = false)
    private BigDecimal contributionSafety;

    @Column(name = "contribution_urgency", nullable = false, precision = 4, scale = 2, updatable = false)
    private BigDecimal contributionUrgency;

    @Column(name = "score", nullable = false, precision = 3, scale = 2, updatable = false)
    private BigDecimal score;

    @Enumerated(EnumType.STRING)
    @Column(name = "score_priority", nullable = false, length = 10, updatable = false)
    private WorkOrderPriority scorePriority;

    @Enumerated(EnumType.STRING)
    @Column(name = "safety_minimum", length = 10, updatable = false)
    private WorkOrderPriority safetyMinimum;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 10, updatable = false)
    private WorkOrderPriority priority;

    protected PriorityAssessment() {
    }

    PriorityAssessment(UUID workOrderId, PriorityWeightSet weightSet, AssessmentCause cause,
            PriorityCalculation calculation) {
        this.workOrderId = Objects.requireNonNull(workOrderId, "workOrderId");
        this.weightSet = Objects.requireNonNull(weightSet, "weightSet");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.ratingCriticality = (short) calculation.factors().criticality();
        this.ratingSeverity = (short) calculation.factors().severity();
        this.ratingImpact = (short) calculation.factors().impact();
        this.ratingSafety = (short) calculation.factors().safetyRisk();
        this.ratingUrgency = (short) calculation.factors().urgency();
        this.contributionCriticality = calculation.contributions().criticality();
        this.contributionSeverity = calculation.contributions().severity();
        this.contributionImpact = calculation.contributions().impact();
        this.contributionSafety = calculation.contributions().safety();
        this.contributionUrgency = calculation.contributions().urgency();
        this.score = calculation.score();
        this.scorePriority = calculation.scorePriority();
        this.safetyMinimum = calculation.safetyMinimum();
        this.priority = calculation.priority();
    }

    UUID getWorkOrderId() {
        return workOrderId;
    }

    /** The five ratings this calculation used. */
    PriorityFactors factors() {
        return new PriorityFactors(ratingCriticality, ratingSeverity, ratingImpact, ratingSafety, ratingUrgency);
    }

    WorkOrderPriority getPriority() {
        return priority;
    }

    BigDecimal getScore() {
        return score;
    }

    PriorityWeightSet getWeightSet() {
        return weightSet;
    }

    AssessmentCause getCause() {
        return cause;
    }

    /** The calculation as it was stored, with the weights and algorithm version it used. */
    PriorityCalculation calculation() {
        return new PriorityCalculation(factors(), new Contributions(contributionCriticality, contributionSeverity,
                contributionImpact, contributionSafety, contributionUrgency), score, scorePriority, safetyMinimum,
                priority, weightSet.getAlgorithmVersion());
    }
}
