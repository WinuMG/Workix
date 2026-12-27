package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.InvestigationTrigger;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A failure investigation (US-10.2): why a breakdown happened. It covers one or more failure reports, which cannot
 * close until it is complete; an investigator works it with findings and a 5 Whys chain (US-10.3) until the root cause
 * is known and every corrective and preventive action (US-10.4) is done.
 * <p>
 * Status: OPEN until someone is assigned or works on it, IN_PROGRESS, COMPLETED; back to IN_PROGRESS when reopened.
 * Only a manual investigation can be CANCELLED.
 */
@Entity
@Table(name = "investigation")
public class Investigation extends OrganizationOwnedEntity {

    /** Steps of a 5 Whys chain: usually five, a few more when the cause lies deeper. */
    public static final int MAX_WHYS = 7;

    public static final int MAX_SUBJECT = 200;

    @Column(name = "number", nullable = false, updatable = false)
    private long number;

    @Column(name = "failure_report_id", updatable = false)
    private UUID failureReportId;

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private UUID equipmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 20, updatable = false)
    private FailureCategory category;

    /** What is investigated when it is not a kind of failure (US-13.3). */
    @Column(name = "subject", length = MAX_SUBJECT, updatable = false)
    private String subject;

    @Column(name = "recommendation_id", updatable = false)
    private UUID recommendationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger", nullable = false, length = 20, updatable = false)
    private InvestigationTrigger trigger;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private InvestigationStatus status = InvestigationStatus.OPEN;

    @Column(name = "investigator_id")
    private UUID investigatorId;

    @Column(name = "assigned_at")
    private Instant assignedAt;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "root_cause_category", length = 20)
    private RootCauseCategory rootCauseCategory;

    @Column(name = "root_cause_summary", length = 1000)
    private String rootCauseSummary;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "completed_by")
    private UUID completedBy;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by")
    private UUID cancelledBy;

    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

    @Column(name = "reopened_count", nullable = false)
    private int reopenedCount;

    @Column(name = "opened_by", updatable = false)
    private UUID openedBy;

    @OneToMany(mappedBy = "investigation", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt, id")
    private List<InvestigationFailure> covered = new ArrayList<>();

    @OneToMany(mappedBy = "investigation", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<InvestigationWhy> whys = new ArrayList<>();

    @OneToMany(mappedBy = "investigation", cascade = CascadeType.PERSIST)
    @OrderBy("createdAt, id")
    private List<InvestigationFinding> findings = new ArrayList<>();

    protected Investigation() {
    }

    /**
     * Opens an investigation of a failure; it covers that failure.
     *
     * @param openedBy empty when the system opened it
     */
    public Investigation(long number, FailureReport report, InvestigationTrigger trigger, LocalDate dueDate,
            UUID openedBy) {
        if (number <= 0) {
            throw new IllegalArgumentException("number must be positive");
        }
        this.number = number;
        this.failureReportId = Objects.requireNonNull(report.getId(), "report must be saved");
        this.equipmentId = report.getEquipmentId();
        this.category = report.getCategory();
        this.trigger = Objects.requireNonNull(trigger, "trigger");
        this.dueDate = Objects.requireNonNull(dueDate, "dueDate");
        this.openedBy = openedBy;
        cover(report.getId());
    }

    /**
     * Opens an investigation of the equipment because a recommendation about it was accepted (US-13.3). It covers no
     * failure and has no failure category.
     *
     * @param subject what is investigated, for example "Repairs take longer than before"
     */
    public static Investigation forRecommendation(long number, UUID equipmentId, String subject,
            UUID recommendationId, LocalDate dueDate, UUID openedBy) {
        if (number <= 0) {
            throw new IllegalArgumentException("number must be positive");
        }
        if (isBlank(subject) || subject.length() > MAX_SUBJECT) {
            throw new IllegalArgumentException("The subject needs 1 to " + MAX_SUBJECT + " characters");
        }
        Investigation investigation = new Investigation();
        investigation.number = number;
        investigation.equipmentId = Objects.requireNonNull(equipmentId, "equipmentId");
        investigation.subject = subject;
        investigation.recommendationId = Objects.requireNonNull(recommendationId, "recommendationId");
        investigation.trigger = InvestigationTrigger.RECOMMENDATION;
        investigation.dueDate = Objects.requireNonNull(dueDate, "dueDate");
        investigation.openedBy = Objects.requireNonNull(openedBy, "openedBy");
        return investigation;
    }

    /** {@code INV-000042}: how people refer to an investigation. */
    public static String formatNumber(long number) {
        return String.format(Locale.ROOT, "INV-%06d", number);
    }

    /** Takes a failure report under this investigation; it cannot close before the investigation is complete. */
    public void cover(UUID reportId) {
        Objects.requireNonNull(reportId, "reportId");
        if (covered.stream().noneMatch(link -> link.getFailureReportId().equals(reportId))) {
            covered.add(new InvestigationFailure(this, reportId));
        }
    }

    /** Gives the investigation to an investigator with a due date; work on it has begun. */
    public void assign(UUID investigator, LocalDate due, Instant at) {
        requireActive("assign");
        investigatorId = Objects.requireNonNull(investigator, "investigator");
        dueDate = Objects.requireNonNull(due, "due");
        assignedAt = Objects.requireNonNull(at, "at");
        begin();
    }

    /** Moves the due date without assigning anyone yet. */
    public void assignDueDate(LocalDate due) {
        requireActive("reschedule");
        dueDate = Objects.requireNonNull(due, "due");
    }

    /** Records what was found; work on it has begun. */
    public void addFinding(UUID author, String text) {
        requireActive("add findings to");
        findings.add(new InvestigationFinding(this, author, text));
        begin();
    }

    /**
     * Replaces the 5 Whys chain (US-10.3), in order; {@code rootCauseIndex} (zero-based) marks the root cause, or is
     * empty while the chain is still a draft.
     *
     * @throws BusinessRuleException {@code INVALID_WHYS} for an empty or too long chain, a blank step or an index
     *                               outside the chain
     */
    public void replaceWhys(List<Why> steps, Integer rootCauseIndex) {
        requireActive("change the 5 Whys of");
        if (steps == null || steps.isEmpty() || steps.size() > MAX_WHYS) {
            throw invalidWhys("A 5 Whys chain has 1 to " + MAX_WHYS + " steps.");
        }
        if (rootCauseIndex != null && (rootCauseIndex < 0 || rootCauseIndex >= steps.size())) {
            throw invalidWhys("The root cause must be one of the steps.");
        }
        if (steps.stream().anyMatch(step -> step == null || isBlank(step.question()) || isBlank(step.answer()))) {
            throw invalidWhys("Every step needs a question and an answer.");
        }
        whys.clear();
        for (int i = 0; i < steps.size(); i++) {
            Why step = steps.get(i);
            whys.add(new InvestigationWhy(this, i + 1, step.question().trim(), step.answer().trim(),
                    rootCauseIndex != null && rootCauseIndex == i));
        }
        begin();
    }

    /** Its fishbone diagram (US-10.5) is being changed; work on it has begun. */
    public void workOnFishbone() {
        requireActive("change the fishbone of");
        begin();
    }

    /**
     * The root cause is known and the actions are done (US-10.2): the failures it covers can close.
     *
     * @param summary             what the root cause is; empty takes the answer of the root cause step
     * @param actionsDone         whether every corrective and preventive action is done or verified
     * @param actionCount         how many actions there are; at least one is needed
     * @throws BusinessRuleException {@code INVESTIGATION_INCOMPLETE} saying what is missing
     */
    public void complete(RootCauseCategory category, String summary, int actionCount, boolean actionsDone, UUID by,
            Instant at) {
        requireActive("complete");
        InvestigationWhy root = rootCause().orElseThrow(() -> incomplete(
                "Mark the root cause in the 5 Whys before completing the investigation."));
        if (category == null) {
            throw incomplete("Choose the category of the root cause.");
        }
        if (actionCount == 0) {
            throw incomplete("Add at least one corrective or preventive action.");
        }
        if (!actionsDone) {
            throw incomplete("Every corrective and preventive action must be done first.");
        }
        rootCauseCategory = category;
        rootCauseSummary = isBlank(summary) ? root.getAnswer() : summary.trim();
        status = InvestigationStatus.COMPLETED;
        completedAt = Objects.requireNonNull(at, "at");
        completedBy = Objects.requireNonNull(by, "by");
        if (investigatorId == null) {
            investigatorId = by;
            assignedAt = at;
        }
    }

    /** A completed investigation needs more work, for example because an action did not work. */
    public void reopen() {
        if (status != InvestigationStatus.COMPLETED) {
            throw new InvalidStateTransitionException("investigation", status, "reopen");
        }
        status = InvestigationStatus.IN_PROGRESS;
        completedAt = null;
        completedBy = null;
        reopenedCount++;
    }

    /**
     * Withdraws an investigation a person opened, by hand or by accepting a recommendation; it covers no failure any
     * more. Investigations the system opened are required (severity, repeat failure) and must be completed instead.
     */
    public void cancel(String reason, UUID by, Instant at) {
        requireActive("cancel");
        if (trigger != InvestigationTrigger.MANUAL && trigger != InvestigationTrigger.RECOMMENDATION) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.INVESTIGATION_REQUIRED,
                    "This investigation is required (" + trigger.name().toLowerCase(Locale.ROOT).replace('_', ' ')
                            + ") and cannot be cancelled; complete it instead.");
        }
        if (isBlank(reason)) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.REASON_REQUIRED, "Say why it is cancelled.");
        }
        status = InvestigationStatus.CANCELLED;
        cancellationReason = reason.trim();
        cancelledBy = Objects.requireNonNull(by, "by");
        cancelledAt = Objects.requireNonNull(at, "at");
        covered.clear();
    }

    /**
     * The ratings of its failure were corrected below the investigation threshold (FR-05): an investigation the system
     * opened for that alone is no longer needed and is withdrawn. Other investigations stay.
     *
     * @return {@code false} when the investigation is not one the ratings alone required
     */
    public boolean withdrawAsNotRequired(UUID by, Instant at) {
        if (!status.isActive() || trigger != InvestigationTrigger.SEVERITY || covered.size() != 1) {
            return false;
        }
        status = InvestigationStatus.CANCELLED;
        cancellationReason = "The corrected ratings no longer require an investigation.";
        cancelledBy = Objects.requireNonNull(by, "by");
        cancelledAt = Objects.requireNonNull(at, "at");
        covered.clear();
        return true;
    }

    /** Past its due date and still to be done. */
    public boolean isOverdue(LocalDate today) {
        return status.isActive() && dueDate.isBefore(today);
    }

    public boolean isInvestigator(UUID userId) {
        return userId != null && userId.equals(investigatorId);
    }

    public Optional<InvestigationWhy> rootCause() {
        return whys.stream().filter(InvestigationWhy::isRootCause).findFirst();
    }

    public List<UUID> coveredReportIds() {
        return covered.stream().map(InvestigationFailure::getFailureReportId).toList();
    }

    private void begin() {
        if (status == InvestigationStatus.OPEN) {
            status = InvestigationStatus.IN_PROGRESS;
        }
    }

    private void requireActive(String action) {
        if (!status.isActive()) {
            throw new InvalidStateTransitionException("investigation", status, action);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static BusinessRuleException invalidWhys(String message) {
        return new BusinessRuleException(FailureAnalysisErrorCode.INVALID_WHYS, message);
    }

    private static BusinessRuleException incomplete(String message) {
        return new BusinessRuleException(FailureAnalysisErrorCode.INVESTIGATION_INCOMPLETE, message);
    }

    public long getNumber() {
        return number;
    }

    public UUID getFailureReportId() {
        return failureReportId;
    }

    public UUID getEquipmentId() {
        return equipmentId;
    }

    /** What is investigated; empty when {@link #getCategory()} says it. */
    public String getSubject() {
        return subject;
    }

    /** The recommendation that led to it; empty for every other trigger. */
    public UUID getRecommendationId() {
        return recommendationId;
    }

    /** The kind of failure; empty when a recommendation led to it. */
    public FailureCategory getCategory() {
        return category;
    }

    public InvestigationTrigger getTrigger() {
        return trigger;
    }

    public InvestigationStatus getStatus() {
        return status;
    }

    public UUID getInvestigatorId() {
        return investigatorId;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public RootCauseCategory getRootCauseCategory() {
        return rootCauseCategory;
    }

    public String getRootCauseSummary() {
        return rootCauseSummary;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public UUID getCompletedBy() {
        return completedBy;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public UUID getCancelledBy() {
        return cancelledBy;
    }

    public String getCancellationReason() {
        return cancellationReason;
    }

    public int getReopenedCount() {
        return reopenedCount;
    }

    public UUID getOpenedBy() {
        return openedBy;
    }

    public List<InvestigationWhy> getWhys() {
        return Collections.unmodifiableList(whys);
    }

    public List<InvestigationFinding> getFindings() {
        return Collections.unmodifiableList(findings);
    }

    /** One step of a 5 Whys chain as entered: the question asked and the answer found. */
    public record Why(String question, String answer) {
    }
}
