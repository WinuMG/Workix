package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.DowntimeReason;
import com.workix.failureanalysis.ProductionImpact;
import com.workix.failureanalysis.internal.domain.DowntimeEvent;
import com.workix.failureanalysis.internal.domain.DowntimeEvent.Details;
import com.workix.failureanalysis.internal.domain.DowntimeSource;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.service.DowntimeService.Closing;
import com.workix.failureanalysis.internal.service.DowntimeService.DowntimeChange;
import com.workix.failureanalysis.internal.service.DowntimeService.DowntimeInput;
import com.workix.failureanalysis.internal.service.DowntimeService.DowntimeView;
import com.workix.failureanalysis.internal.service.DowntimeService.SplitResult;
import com.workix.failureanalysis.internal.web.FailureReportDtos.EquipmentReference;
import com.workix.failureanalysis.internal.web.FailureReportDtos.PersonReference;
import com.workix.failureanalysis.internal.web.FailureReportDtos.WorkOrderReference;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Request and response bodies of the downtime API (US-06.2). */
final class DowntimeDtos {

    private DowntimeDtos() {
    }

    /**
     * Downtime recorded by a person.
     *
     * @param endedAt         empty while the equipment is still down: the equipment is then set to Stopped
     * @param failureReportId the breakdown behind it; its work order is linked too when none is given
     * @param lostProduction  units of product not made, when known
     * @param notes           required for the reason OTHER
     */
    record CreateDowntimeRequest(
            @NotNull UUID equipmentId,
            @NotNull Instant startedAt,
            Instant endedAt,
            @NotNull DowntimeReason reason,
            @NotNull ProductionImpact productionImpact,
            @DecimalMin("0.000") @Digits(integer = 9, fraction = 3) BigDecimal lostProduction,
            @Size(max = 1000) String notes,
            UUID failureReportId,
            UUID workOrderId) {

        DowntimeInput toInput() {
            return new DowntimeInput(equipmentId, startedAt, endedAt,
                    new Details(reason, productionImpact, lostProduction, notes), failureReportId, workOrderId);
        }
    }

    /**
     * A correction of an event (06.2.4). Send the whole event as it should be.
     *
     * @param endedAt empty for an open event (close it to end it); required for a closed one
     */
    record UpdateDowntimeRequest(
            @NotNull Instant startedAt,
            Instant endedAt,
            @NotNull DowntimeReason reason,
            @NotNull ProductionImpact productionImpact,
            @DecimalMin("0.000") @Digits(integer = 9, fraction = 3) BigDecimal lostProduction,
            @Size(max = 1000) String notes,
            UUID failureReportId,
            UUID workOrderId,
            @NotNull Long version) {

        DowntimeChange toChange() {
            return new DowntimeChange(startedAt, endedAt, new Details(reason, productionImpact, lostProduction, notes),
                    failureReportId, workOrderId);
        }
    }

    /**
     * Ends an open event; the equipment is set to Running.
     *
     * @param endedAt          when the equipment ran again; empty for now
     * @param productionImpact empty keeps the recorded impact, as do the other empty values
     */
    record CloseDowntimeRequest(
            Instant endedAt,
            ProductionImpact productionImpact,
            @DecimalMin("0.000") @Digits(integer = 9, fraction = 3) BigDecimal lostProduction,
            @Size(max = 1000) String notes,
            @NotNull Long version) {

        Closing toClosing() {
            return new Closing(endedAt, productionImpact, lostProduction, notes);
        }
    }

    /**
     * Splits an event at {@code at}: the first part keeps its details, the second gets these.
     *
     * @param at a moment strictly inside the period
     */
    record SplitDowntimeRequest(
            @NotNull Instant at,
            @NotNull DowntimeReason reason,
            @NotNull ProductionImpact productionImpact,
            @DecimalMin("0.000") @Digits(integer = 9, fraction = 3) BigDecimal lostProduction,
            @Size(max = 1000) String notes,
            @NotNull Long version) {

        Details secondPart() {
            return new Details(reason, productionImpact, lostProduction, notes);
        }
    }

    /** @param numberLabel for example {@code FR-000042} */
    record FailureReportReference(UUID id, String numberLabel) {

        static FailureReportReference of(FailureReport report) {
            return report == null ? null
                    : new FailureReportReference(report.getId(), FailureReport.formatNumber(report.getNumber()));
        }
    }

    /**
     * One downtime event.
     *
     * @param endedAt         empty while the equipment is still down
     * @param durationMinutes how long it lasted; for an open event, so far
     * @param planned         whether the reason is planned downtime (planned maintenance, changeover)
     * @param source          BREAKDOWN (opened by a breakdown report), MANUAL or SPLIT
     * @param closedBy        empty while open, or when the system closed it
     */
    record DowntimeResponse(UUID id, EquipmentReference equipment, Instant startedAt, Instant endedAt, boolean open,
            long durationMinutes, DowntimeReason reason, boolean planned, ProductionImpact productionImpact,
            BigDecimal lostProduction, String notes, DowntimeSource source, FailureReportReference failureReport,
            WorkOrderReference workOrder, PersonReference openedBy, PersonReference closedBy, Instant createdAt,
            Instant updatedAt, long version) {

        static DowntimeResponse of(DowntimeView view) {
            DowntimeEvent event = view.event();
            return new DowntimeResponse(event.getId(), EquipmentReference.of(view.equipment()), event.getStartedAt(),
                    event.getEndedAt(), event.isOpen(), event.duration(view.now()).toMinutes(), event.getReason(),
                    event.getReason().planned(), event.getProductionImpact(), event.getLostProduction(),
                    event.getNotes(), event.getSource(), FailureReportReference.of(view.failureReport()),
                    WorkOrderReference.of(view.workOrder()), PersonReference.of(event.getOpenedBy(), view.people()),
                    PersonReference.of(event.getClosedBy(), view.people()), event.getCreatedAt(),
                    event.getUpdatedAt(), event.getVersion());
        }
    }

    /** The two parts of a split event, in time order. */
    record SplitDowntimeResponse(DowntimeResponse first, DowntimeResponse second) {

        static SplitDowntimeResponse of(SplitResult result) {
            return new SplitDowntimeResponse(DowntimeResponse.of(result.first()), DowntimeResponse.of(result.second()));
        }
    }
}
