package com.workix.recommendation.internal.domain;

import com.workix.recommendation.ReviewOutcome;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Whether a completed recommendation helped (US-13.4). The job measures it once, after the 90 days; the numbers never
 * change afterwards. A manager confirms the result and can decide otherwise than the numbers suggest.
 */
@Entity
@Table(name = "recommendation_review")
public class RecommendationReview extends OrganizationOwnedEntity {

    @Column(name = "recommendation_id", nullable = false, updatable = false)
    private UUID recommendationId;

    @Column(name = "measure", nullable = false, length = 100, updatable = false)
    private String measure;

    @Column(name = "unit", length = 20, updatable = false)
    private String unit;

    @Column(name = "before_value", precision = 16, scale = 2, updatable = false)
    private BigDecimal beforeValue;

    @Column(name = "after_value", precision = 16, scale = 2, updatable = false)
    private BigDecimal afterValue;

    @Column(name = "before_from", nullable = false, updatable = false)
    private LocalDate beforeFrom;

    @Column(name = "before_to", nullable = false, updatable = false)
    private LocalDate beforeTo;

    @Column(name = "after_from", nullable = false, updatable = false)
    private LocalDate afterFrom;

    @Column(name = "after_to", nullable = false, updatable = false)
    private LocalDate afterTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "suggested_outcome", length = 20, updatable = false)
    private ReviewOutcome suggestedOutcome;

    @Column(name = "note", length = 500, updatable = false)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", length = 20)
    private ReviewOutcome outcome;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "confirmed_by")
    private UUID confirmedBy;

    @Column(name = "confirmation_note", length = 500)
    private String confirmationNote;

    protected RecommendationReview() {
    }

    /** @param noChangePercent see {@link Comparison#suggestion} */
    public RecommendationReview(UUID recommendationId, ReviewPeriods periods, Comparison comparison,
            int noChangePercent) {
        this.recommendationId = Objects.requireNonNull(recommendationId, "recommendationId");
        this.measure = comparison.measure();
        this.unit = comparison.unit();
        this.beforeValue = comparison.before();
        this.afterValue = comparison.after();
        this.beforeFrom = periods.before().from();
        this.beforeTo = periods.before().to();
        this.afterFrom = periods.after().from();
        this.afterTo = periods.after().to();
        this.suggestedOutcome = comparison.suggestion(noChangePercent).orElse(null);
        this.note = comparison.note();
    }

    /** {@link Recommendation#effectivenessReviewed()} makes sure this happens once. */
    public void confirm(ReviewOutcome result, String why, UUID by, Instant at) {
        outcome = Objects.requireNonNull(result, "result");
        confirmationNote = why == null || why.isBlank() ? null : why.trim();
        confirmedBy = Objects.requireNonNull(by, "by");
        confirmedAt = Objects.requireNonNull(at, "at");
    }

    public UUID getRecommendationId() {
        return recommendationId;
    }

    public String getMeasure() {
        return measure;
    }

    public String getUnit() {
        return unit;
    }

    public BigDecimal getBeforeValue() {
        return beforeValue;
    }

    public BigDecimal getAfterValue() {
        return afterValue;
    }

    public LocalDate getBeforeFrom() {
        return beforeFrom;
    }

    public LocalDate getBeforeTo() {
        return beforeTo;
    }

    public LocalDate getAfterFrom() {
        return afterFrom;
    }

    public LocalDate getAfterTo() {
        return afterTo;
    }

    /** What the numbers suggest; empty when it could not be measured. */
    public ReviewOutcome getSuggestedOutcome() {
        return suggestedOutcome;
    }

    public String getNote() {
        return note;
    }

    /** What the manager confirmed; empty until then. */
    public ReviewOutcome getOutcome() {
        return outcome;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public UUID getConfirmedBy() {
        return confirmedBy;
    }

    public String getConfirmationNote() {
        return confirmationNote;
    }
}
