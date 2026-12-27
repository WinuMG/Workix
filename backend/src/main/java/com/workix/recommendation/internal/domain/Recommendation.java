package com.workix.recommendation.internal.domain;

import com.workix.recommendation.RecommendationErrorCode;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.RecommendationSubject;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import com.workix.workorder.WorkOrderPriority;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Something a rule recommends about one piece of equipment or one part (US-13.1, US-13.2; FR-10).
 * <p>
 * PENDING_REVIEW until someone decides; while it waits, its evidence follows what the rule finds, and it expires when
 * the problem is gone. Rejected with a reason, or accepted: ACCEPTED when only acknowledged, IN_PROGRESS when it led
 * to a work order, an investigation or a purchase request, COMPLETED when that is finished. From the decision on the
 * evidence stays as the person who decided saw it. After 90 days its effect is measured, and EFFECTIVENESS_REVIEWED
 * once a manager confirmed the result (US-13.4, {@link RecommendationReview}).
 */
@Entity
@Table(name = "recommendation")
public class Recommendation extends OrganizationOwnedEntity {

    @Column(name = "number", nullable = false, updatable = false)
    private long number;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule", nullable = false, length = 30, updatable = false)
    private RecommendationRule rule;

    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 20, updatable = false)
    private RecommendationSubject subjectType;

    @Column(name = "subject_id", nullable = false, updatable = false)
    private UUID subjectId;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 10)
    private WorkOrderPriority priority;

    /** Written by the database from the priority; the list sorts by it. */
    @Column(name = "priority_rank", insertable = false, updatable = false)
    private Short priorityRank;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private RecommendationStatus status = RecommendationStatus.PENDING_REVIEW;

    @Column(name = "summary", nullable = false, length = 500)
    private String summary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence", nullable = false)
    private Evidence evidence;

    @Column(name = "generated_at", nullable = false, updatable = false)
    private Instant generatedAt;

    @Column(name = "evidence_updated_at", nullable = false)
    private Instant evidenceUpdatedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "review_note", length = 500)
    private String reviewNote;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "closing_note", length = 500)
    private String closingNote;

    @Column(name = "condition_cleared_at")
    private Instant conditionClearedAt;

    @OneToMany(mappedBy = "recommendation", cascade = CascadeType.ALL)
    @BatchSize(size = 100)
    @OrderBy("createdAt, id")
    private List<RecommendationAction> actions = new ArrayList<>();

    protected Recommendation() {
    }

    public Recommendation(long number, RecommendationRule rule, UUID subjectId, Finding finding, Instant at) {
        if (number <= 0) {
            throw new IllegalArgumentException("number must be positive");
        }
        this.number = number;
        this.rule = Objects.requireNonNull(rule, "rule");
        this.subjectType = rule.subject();
        this.subjectId = Objects.requireNonNull(subjectId, "subjectId");
        this.generatedAt = Objects.requireNonNull(at, "at");
        take(finding, at);
    }

    /** {@code REC-000042}: how people refer to a recommendation. */
    public static String formatNumber(long number) {
        return String.format(Locale.ROOT, "REC-%06d", number);
    }

    /**
     * The rule still finds the problem: while nobody has decided, the evidence follows.
     *
     * @return {@code false} when nothing changed
     */
    public boolean update(Finding finding, Instant at) {
        if (status != RecommendationStatus.PENDING_REVIEW || (finding.priority() == priority
                && finding.summary().equals(summary) && finding.evidence().equals(evidence))) {
            return false;
        }
        take(finding, at);
        return true;
    }

    private void take(Finding finding, Instant at) {
        priority = finding.priority();
        summary = finding.summary();
        evidence = finding.evidence();
        evidenceUpdatedAt = at;
    }

    /**
     * Someone follows the recommendation (US-13.2).
     *
     * @param note optional
     */
    public void accept(String note, UUID by, Instant at) {
        review(RecommendationStatus.ACCEPTED, "accept", trimmed(note), by, at);
    }

    /**
     * The work order, or the investigations, the accepted recommendation led to.
     *
     * @param work at least one
     */
    public void startWork(Collection<Work> work) {
        if (status != RecommendationStatus.ACCEPTED) {
            throw new InvalidStateTransitionException("recommendation", status, "start the work of");
        }
        if (work.isEmpty()) {
            throw new IllegalArgumentException("Starting work needs work");
        }
        work.stream().distinct().map(each -> new RecommendationAction(this, each)).forEach(actions::add);
        status = RecommendationStatus.IN_PROGRESS;
    }

    /** @throws BusinessRuleException {@code REASON_REQUIRED} without a reason */
    public void reject(String reason, UUID by, Instant at) {
        String why = trimmed(reason);
        if (why == null) {
            throw new BusinessRuleException(RecommendationErrorCode.REASON_REQUIRED,
                    "Say why the recommendation is rejected.");
        }
        review(RecommendationStatus.REJECTED, "reject", why, by, at);
    }

    private void review(RecommendationStatus decision, String action, String note, UUID by, Instant at) {
        if (status != RecommendationStatus.PENDING_REVIEW) {
            throw new InvalidStateTransitionException("recommendation", status, action);
        }
        status = decision;
        reviewNote = note;
        reviewedBy = Objects.requireNonNull(by, "by");
        reviewedAt = Objects.requireNonNull(at, "at");
    }

    /** The result of a piece of its work. */
    public void workFinished(RecommendationAction action, ActionStatus result, Instant at) {
        if (!actions.contains(action)) {
            throw new IllegalArgumentException("The action belongs to another recommendation");
        }
        action.finish(result, at);
    }

    /**
     * Closes an accepted recommendation when all its work is finished: completed, or expired when every piece of it was
     * cancelled, so the rule can recommend it again if the problem is still there.
     *
     * @return {@code false} while some work is still to be done
     */
    public boolean closeWhenWorkIsFinished(Instant at) {
        if (status != RecommendationStatus.IN_PROGRESS
                || actions.stream().anyMatch(action -> action.getStatus() == ActionStatus.OPEN)) {
            return false;
        }
        if (actions.stream().anyMatch(action -> action.getStatus() == ActionStatus.DONE)) {
            close(RecommendationStatus.COMPLETED, null, at);
        } else {
            close(RecommendationStatus.EXPIRED, "The work it led to was cancelled.", at);
        }
        return true;
    }

    /**
     * The rule no longer finds the problem. Undecided it expires; one that was only acknowledged, or that only waits
     * for a purchase, is completed. One with other work waits for that, and a rejected one lets the rule speak up again
     * the next time.
     *
     * @return whether the status changed
     */
    public boolean conditionCleared(Instant at) {
        switch (status) {
            case PENDING_REVIEW -> {
                close(RecommendationStatus.EXPIRED, "The problem was gone before the review.", at);
                return true;
            }
            case ACCEPTED -> {
                close(RecommendationStatus.COMPLETED, null, at);
                return true;
            }
            case IN_PROGRESS -> {
                // The spare is back in stock, whichever way it came: that was the point of the purchase request.
                if (actions.stream().anyMatch(action -> action.getType() != ActionType.PURCHASE_REQUEST)) {
                    return false;
                }
                actions.forEach(action -> action.finish(ActionStatus.DONE, at));
                close(RecommendationStatus.COMPLETED, null, at);
                return true;
            }
            default -> {
                if (conditionClearedAt == null && !status.isOpen()) {
                    conditionClearedAt = at;
                }
                return false;
            }
        }
    }

    /**
     * Whether the rule should not raise the same problem again yet: it was rejected less than {@code quiet} ago and has
     * been there ever since. Otherwise a rejected recommendation would be back the next night.
     */
    public boolean keepsQuiet(Duration quiet, Instant now) {
        return status == RecommendationStatus.REJECTED && conditionClearedAt == null
                && now.isBefore(reviewedAt.plus(quiet));
    }

    /**
     * A manager confirmed whether it helped (US-13.4).
     *
     * @throws InvalidStateTransitionException unless it is completed and not reviewed yet
     */
    public void effectivenessReviewed() {
        if (status != RecommendationStatus.COMPLETED) {
            throw new InvalidStateTransitionException("recommendation", status, "review the effect of");
        }
        status = RecommendationStatus.EFFECTIVENESS_REVIEWED;
    }

    private void close(RecommendationStatus result, String note, Instant at) {
        status = result;
        closingNote = note;
        closedAt = Objects.requireNonNull(at, "at");
    }

    private static String trimmed(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    public long getNumber() {
        return number;
    }

    public RecommendationRule getRule() {
        return rule;
    }

    public RecommendationSubject getSubjectType() {
        return subjectType;
    }

    public UUID getSubjectId() {
        return subjectId;
    }

    public WorkOrderPriority getPriority() {
        return priority;
    }

    public RecommendationStatus getStatus() {
        return status;
    }

    public String getSummary() {
        return summary;
    }

    public Evidence getEvidence() {
        return evidence;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public Instant getEvidenceUpdatedAt() {
        return evidenceUpdatedAt;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public UUID getReviewedBy() {
        return reviewedBy;
    }

    public String getReviewNote() {
        return reviewNote;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public String getClosingNote() {
        return closingNote;
    }

    public List<RecommendationAction> getActions() {
        return Collections.unmodifiableList(actions);
    }
}
