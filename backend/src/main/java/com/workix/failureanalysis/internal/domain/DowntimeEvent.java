package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.DowntimeReason;
import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.ProductionImpact;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A period in which a piece of equipment could not run (US-06.2), from {@code startedAt} up to, not including,
 * {@code endedAt}; open while {@code endedAt} is empty. The database keeps the periods of one piece of equipment from
 * overlapping ({@code ex_downtime_event_no_overlap}), so there is at most one open event per equipment.
 */
@Entity
@Table(name = "downtime_event")
public class DowntimeEvent extends OrganizationOwnedEntity {

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private UUID equipmentId;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 30)
    private DowntimeReason reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "production_impact", nullable = false, length = 20)
    private ProductionImpact productionImpact;

    @Column(name = "lost_production", precision = 12, scale = 3)
    private BigDecimal lostProduction;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20, updatable = false)
    private DowntimeSource source;

    @Column(name = "failure_report_id")
    private UUID failureReportId;

    @Column(name = "work_order_id")
    private UUID workOrderId;

    @Column(name = "source_event_id", updatable = false)
    private UUID sourceEventId;

    @Column(name = "opened_by", updatable = false)
    private UUID openedBy;

    @Column(name = "closed_by")
    private UUID closedBy;

    protected DowntimeEvent() {
    }

    /**
     * @param endedAt  empty while the equipment is still down
     * @param openedBy who recorded it; empty when the system did
     */
    public DowntimeEvent(UUID equipmentId, Instant startedAt, Instant endedAt, Details details,
            DowntimeSource source, UUID openedBy) {
        this.equipmentId = Objects.requireNonNull(equipmentId, "equipmentId");
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt");
        requireEndAfterStart(startedAt, endedAt);
        this.endedAt = endedAt;
        this.source = Objects.requireNonNull(source, "source");
        this.openedBy = openedBy;
        this.closedBy = endedAt == null ? null : openedBy;
        describe(details);
    }

    /**
     * The unplanned downtime a breakdown that stopped the equipment opens (US-06.2), linked to the report and its
     * corrective work order.
     *
     * @param sourceEventId the {@code FailureReported} event, so a redelivered event opens nothing twice
     */
    public static DowntimeEvent openedByBreakdown(UUID equipmentId, Instant startedAt, ProductionImpact impact,
            UUID failureReportId, UUID workOrderId, UUID sourceEventId, UUID reportedBy) {
        DowntimeEvent event = new DowntimeEvent(equipmentId, startedAt, null,
                new Details(DowntimeReason.BREAKDOWN, impact, null, null), DowntimeSource.BREAKDOWN, reportedBy);
        event.failureReportId = failureReportId;
        event.workOrderId = workOrderId;
        event.sourceEventId = Objects.requireNonNull(sourceEventId, "sourceEventId");
        return event;
    }

    public boolean isOpen() {
        return endedAt == null;
    }

    /**
     * The equipment runs again from {@code at}.
     *
     * @param by who closed it; empty when the system did
     */
    public void close(Instant at, UUID by) {
        if (!isOpen()) {
            throw new InvalidStateTransitionException("downtime event", "CLOSED", "close");
        }
        requireEndAfterStart(startedAt, Objects.requireNonNull(at, "at"));
        endedAt = at;
        closedBy = by;
    }

    /**
     * Splits the event at {@code at} (US-06.2), for example when the reason changed while the equipment was down:
     * this event ends at {@code at} and the returned new event covers the rest, with its own details and the same
     * links. The two parts touch without a gap or an overlap. An open event's second part stays open.
     *
     * @throws BusinessRuleException {@code SPLIT_OUTSIDE_PERIOD} unless {@code at} lies strictly inside the period
     */
    public DowntimeEvent splitAt(Instant at, Details secondPart, UUID by) {
        Objects.requireNonNull(at, "at");
        if (!at.isAfter(startedAt) || (endedAt != null && !at.isBefore(endedAt))) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.SPLIT_OUTSIDE_PERIOD,
                    "A downtime event can only be split at a moment after it started"
                            + (endedAt == null ? "." : " and before it ended."));
        }
        DowntimeEvent second = new DowntimeEvent(equipmentId, at, endedAt, secondPart, DowntimeSource.SPLIT, by);
        second.closedBy = closedBy;
        second.failureReportId = failureReportId;
        second.workOrderId = workOrderId;
        endedAt = at;
        closedBy = by;
        return second;
    }

    /** Records the reason and the production impact (US-06.2, 06.2.4). */
    public void describe(Details details) {
        Objects.requireNonNull(details, "details");
        reason = details.reason();
        productionImpact = details.productionImpact();
        lostProduction = details.lostProduction();
        notes = details.notes();
    }

    /**
     * Corrects the period. An open event stays open ({@code end} must be empty) and a closed one stays closed: closing
     * is its own action, and an event is never reopened.
     */
    public void reschedule(Instant start, Instant end) {
        Objects.requireNonNull(start, "start");
        if (isOpen() != (end == null)) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.DOWNTIME_ENDS_BEFORE_START, isOpen()
                    ? "The equipment is still down: close the downtime to give it an end."
                    : "A closed downtime event needs an end.");
        }
        requireEndAfterStart(start, end);
        startedAt = start;
        endedAt = end;
    }

    /** Links the breakdown report and the work order behind the downtime (US-06.2, 06.2.4); empty unlinks. */
    public void link(UUID failureReportId, UUID workOrderId) {
        this.failureReportId = failureReportId;
        this.workOrderId = workOrderId;
    }

    /** How long the equipment was down; for an open event, so far. */
    public Duration duration(Instant now) {
        Instant end = endedAt != null ? endedAt : now;
        return end.isAfter(startedAt) ? Duration.between(startedAt, end) : Duration.ZERO;
    }

    private static void requireEndAfterStart(Instant start, Instant end) {
        if (end != null && !end.isAfter(start)) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.DOWNTIME_ENDS_BEFORE_START,
                    "A downtime period must end after it starts.");
        }
    }

    public UUID getEquipmentId() {
        return equipmentId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public DowntimeReason getReason() {
        return reason;
    }

    public ProductionImpact getProductionImpact() {
        return productionImpact;
    }

    public BigDecimal getLostProduction() {
        return lostProduction;
    }

    public String getNotes() {
        return notes;
    }

    public DowntimeSource getSource() {
        return source;
    }

    public UUID getFailureReportId() {
        return failureReportId;
    }

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public UUID getSourceEventId() {
        return sourceEventId;
    }

    public UUID getOpenedBy() {
        return openedBy;
    }

    public UUID getClosedBy() {
        return closedBy;
    }

    /**
     * What a downtime event was about.
     *
     * @param lostProduction units of product not made because of it, when known
     * @param notes          required for {@link DowntimeReason#OTHER}
     */
    public record Details(DowntimeReason reason, ProductionImpact productionImpact, BigDecimal lostProduction,
            String notes) {

        public Details {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(productionImpact, "productionImpact");
            notes = notes == null || notes.isBlank() ? null : notes.trim();
            if (lostProduction != null && lostProduction.signum() < 0) {
                throw new IllegalArgumentException("lostProduction must not be negative");
            }
            if (reason == DowntimeReason.OTHER && notes == null) {
                throw new BusinessRuleException(FailureAnalysisErrorCode.DOWNTIME_NOTE_REQUIRED,
                        "Say what happened when the reason is Other.");
            }
        }
    }
}
