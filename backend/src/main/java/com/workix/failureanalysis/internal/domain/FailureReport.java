package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReportStatus;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import com.workix.workorder.WorkOrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * A reported equipment breakdown (FR-05, US-06.1): when it failed, the symptoms, whether the equipment stopped, the
 * category and the severity, production impact and safety risk ratings. The reported ratings are kept as entered; the
 * maintenance manager confirms or corrects the ratings that apply.
 * <p>
 * Lifecycle (US-06.3): REPORTED, IN_REPAIR, RESOLVED, CLOSED, always derived from the corrective work order and the
 * investigation, never set directly.
 */
@Entity
@Table(name = "failure_report")
public class FailureReport extends OrganizationOwnedEntity {

    /** From this severity or safety risk on, the failure must be investigated (FR-05). */
    private static final int INVESTIGATION_THRESHOLD = 4;

    @Column(name = "number", nullable = false, updatable = false)
    private long number;

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private UUID equipmentId;

    @Column(name = "component_id", updatable = false)
    private UUID componentId;

    @Column(name = "failed_at", nullable = false, updatable = false)
    private Instant failedAt;

    @Column(name = "symptoms", nullable = false, length = 2000, updatable = false)
    private String symptoms;

    @Column(name = "equipment_stopped", nullable = false, updatable = false)
    private boolean equipmentStopped;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 20, updatable = false)
    private FailureCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FailureReportStatus status = FailureReportStatus.REPORTED;

    @Column(name = "reported_severity", nullable = false, updatable = false)
    private short reportedSeverity;

    @Column(name = "reported_impact", nullable = false, updatable = false)
    private short reportedImpact;

    @Column(name = "reported_safety_risk", nullable = false, updatable = false)
    private short reportedSafetyRisk;

    @Column(name = "severity", nullable = false)
    private short severity;

    @Column(name = "production_impact", nullable = false)
    private short productionImpact;

    @Column(name = "safety_risk", nullable = false)
    private short safetyRisk;

    @Column(name = "reported_by", nullable = false, updatable = false)
    private UUID reportedBy;

    @Column(name = "work_order_id")
    private UUID workOrderId;

    @Column(name = "assessment_confirmed_by")
    private UUID assessmentConfirmedBy;

    @Column(name = "assessment_confirmed_at")
    private Instant assessmentConfirmedAt;

    protected FailureReport() {
    }

    public FailureReport(long number, UUID equipmentId, UUID componentId, Instant failedAt, String symptoms,
            boolean equipmentStopped, FailureCategory category, Ratings ratings, UUID reportedBy) {
        if (number <= 0) {
            throw new IllegalArgumentException("number must be positive");
        }
        String cleanSymptoms = symptoms == null ? null : symptoms.trim();
        if (cleanSymptoms == null || cleanSymptoms.isEmpty()) {
            throw new IllegalArgumentException("symptoms are required");
        }
        this.number = number;
        this.equipmentId = Objects.requireNonNull(equipmentId, "equipmentId");
        this.componentId = componentId;
        this.failedAt = Objects.requireNonNull(failedAt, "failedAt");
        this.symptoms = cleanSymptoms;
        this.equipmentStopped = equipmentStopped;
        this.category = Objects.requireNonNull(category, "category");
        this.reportedSeverity = (short) ratings.severity();
        this.reportedImpact = (short) ratings.productionImpact();
        this.reportedSafetyRisk = (short) ratings.safetyRisk();
        this.severity = reportedSeverity;
        this.productionImpact = reportedImpact;
        this.safetyRisk = reportedSafetyRisk;
        this.reportedBy = Objects.requireNonNull(reportedBy, "reportedBy");
    }

    /** {@code FR-000042}: how people refer to a failure report. */
    public static String formatNumber(long number) {
        return String.format(Locale.ROOT, "FR-%06d", number);
    }

    /** The corrective work order created for this report, in the same transaction. */
    public void linkWorkOrder(UUID id) {
        if (workOrderId != null && !workOrderId.equals(id)) {
            throw new IllegalStateException("Failure report " + formatNumber(number) + " already has a work order");
        }
        workOrderId = Objects.requireNonNull(id, "id");
    }

    /**
     * The maintenance manager confirms the ratings, or corrects them (US-06.1, 06.1.5). Confirming again later is
     * allowed; the latest confirmer is kept.
     *
     * @return {@code true} when the ratings changed, so the priority must be calculated again
     */
    public boolean assess(Ratings ratings, UUID by, Instant at) {
        boolean changed = ratings.severity() != severity || ratings.productionImpact() != productionImpact
                || ratings.safetyRisk() != safetyRisk;
        severity = (short) ratings.severity();
        productionImpact = (short) ratings.productionImpact();
        safetyRisk = (short) ratings.safetyRisk();
        assessmentConfirmedBy = Objects.requireNonNull(by, "by");
        assessmentConfirmedAt = Objects.requireNonNull(at, "at");
        return changed;
    }

    /** Severity or safety risk of 4 or more (FR-05), by the ratings that apply. */
    public boolean requiresInvestigation() {
        return severity >= INVESTIGATION_THRESHOLD || safetyRisk >= INVESTIGATION_THRESHOLD;
    }

    /**
     * Moves the report to the status that fits its work order (US-06.3). The status depends only on the arguments and
     * the ratings, not on the previous status, so following the same work order twice changes nothing, a rejected
     * repair goes back to IN_REPAIR, and a closed report whose corrected ratings now require an investigation goes
     * back to RESOLVED.
     *
     * @param order the current status of the corrective work order
     * @return {@code true} when the status changed
     */
    public boolean follow(WorkOrderStatus order, InvestigationState investigation) {
        FailureReportStatus next = switch (order) {
            case OPEN, ASSIGNED, CANCELLED -> FailureReportStatus.REPORTED;
            case IN_PROGRESS, ON_HOLD -> FailureReportStatus.IN_REPAIR;
            case COMPLETED -> FailureReportStatus.RESOLVED;
            case CLOSED -> investigation == InvestigationState.OPEN
                    ? FailureReportStatus.RESOLVED
                    : FailureReportStatus.CLOSED;
        };
        boolean changed = next != status;
        status = next;
        return changed;
    }

    public Ratings reportedRatings() {
        return new Ratings(reportedSeverity, reportedImpact, reportedSafetyRisk);
    }

    public Ratings ratings() {
        return new Ratings(severity, productionImpact, safetyRisk);
    }

    public long getNumber() {
        return number;
    }

    public UUID getEquipmentId() {
        return equipmentId;
    }

    public UUID getComponentId() {
        return componentId;
    }

    public Instant getFailedAt() {
        return failedAt;
    }

    public String getSymptoms() {
        return symptoms;
    }

    public boolean isEquipmentStopped() {
        return equipmentStopped;
    }

    public FailureCategory getCategory() {
        return category;
    }

    public FailureReportStatus getStatus() {
        return status;
    }

    public UUID getReportedBy() {
        return reportedBy;
    }

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public UUID getAssessmentConfirmedBy() {
        return assessmentConfirmedBy;
    }

    public Instant getAssessmentConfirmedAt() {
        return assessmentConfirmedAt;
    }

    /**
     * The severity S, production impact I and safety risk R ratings of FR-07, each 1 to 5.
     */
    public record Ratings(int severity, int productionImpact, int safetyRisk) {

        public Ratings {
            for (int rating : new int[] {severity, productionImpact, safetyRisk}) {
                if (rating < 1 || rating > 5) {
                    throw new IllegalArgumentException("Ratings are from 1 to 5, was " + rating);
                }
            }
        }
    }
}
