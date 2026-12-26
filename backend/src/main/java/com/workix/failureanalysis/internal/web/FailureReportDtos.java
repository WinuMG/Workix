package com.workix.failureanalysis.internal.web;

import com.workix.equipment.EquipmentCatalog.ComponentSummary;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReportStatus;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReport.Ratings;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.InvestigationState;
import com.workix.failureanalysis.internal.service.Investigations;
import com.workix.failureanalysis.internal.service.FailureReportService.ReportInput;
import com.workix.failureanalysis.internal.service.FailureReportService.ReportView;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Request and response bodies of the breakdown report API (US-06.1). */
final class FailureReportDtos {

    private FailureReportDtos() {
    }

    /**
     * A breakdown as the reporter saw it (FR-05).
     *
     * @param componentId      the failed part of the equipment, if known
     * @param failedAt         when it failed (not in the future)
     * @param equipmentStopped whether the equipment stopped; opens unplanned downtime (US-06.2)
     * @param severity         S, 1 cosmetic to 5 major damage spreading to other parts
     * @param productionImpact I, 1 none to 5 several lines or the whole plant stopped
     * @param safetyRisk       R, 1 no credible hazard to 5 life-threatening or a regulatory breach
     */
    record ReportBreakdownRequest(
            @NotNull UUID equipmentId,
            UUID componentId,
            @NotNull Instant failedAt,
            @NotBlank @Size(max = 2000) String symptoms,
            @NotNull Boolean equipmentStopped,
            @NotNull FailureCategory category,
            @NotNull @Min(1) @Max(5) Integer severity,
            @NotNull @Min(1) @Max(5) Integer productionImpact,
            @NotNull @Min(1) @Max(5) Integer safetyRisk) {

        ReportInput toInput() {
            return new ReportInput(equipmentId, componentId, failedAt, symptoms, equipmentStopped, category,
                    new Ratings(severity, productionImpact, safetyRisk));
        }
    }

    /** The ratings the maintenance manager confirms (unchanged) or corrects. */
    record AssessmentRequest(
            @NotNull @Min(1) @Max(5) Integer severity,
            @NotNull @Min(1) @Max(5) Integer productionImpact,
            @NotNull @Min(1) @Max(5) Integer safetyRisk,
            @NotNull Long version) {

        Ratings toRatings() {
            return new Ratings(severity, productionImpact, safetyRisk);
        }
    }

    record RatingsResponse(int severity, int productionImpact, int safetyRisk) {

        static RatingsResponse of(Ratings ratings) {
            return new RatingsResponse(ratings.severity(), ratings.productionImpact(), ratings.safetyRisk());
        }
    }

    record EquipmentReference(UUID id, String assetCode, String name, EquipmentStatus status) {

        static EquipmentReference of(EquipmentSummary equipment) {
            return equipment == null ? null
                    : new EquipmentReference(equipment.id(), equipment.assetCode(), equipment.name(),
                            equipment.status());
        }
    }

    record ComponentReference(UUID id, String name, boolean active) {

        static ComponentReference of(ComponentSummary component) {
            return component == null ? null : new ComponentReference(component.id(), component.name(),
                    component.active());
        }
    }

    record PersonReference(UUID id, String fullName, boolean active) {

        static PersonReference of(UUID id, Map<UUID, UserSummary> people) {
            if (id == null) {
                return null;
            }
            UserSummary person = people.get(id);
            return person == null ? new PersonReference(id, null, false)
                    : new PersonReference(id, person.fullName(), person.active());
        }
    }

    /** @param numberLabel for example {@code WO-000042} */
    record WorkOrderReference(UUID id, String numberLabel, WorkOrderStatus status, WorkOrderPriority priority,
            BigDecimal priorityScore) {

        static WorkOrderReference of(WorkOrderSummary order) {
            return order == null ? null : new WorkOrderReference(order.id(), order.numberLabel(), order.status(),
                    order.priority(), order.priorityScore());
        }
    }

    /** @param numberLabel for example {@code INV-000042} */
    record InvestigationReference(UUID id, String numberLabel, InvestigationStatus status) {

        static InvestigationReference of(Investigations.Coverage coverage) {
            return coverage == null ? null : new InvestigationReference(coverage.investigationId(),
                    Investigation.formatNumber(coverage.number()), coverage.status());
        }
    }

    /**
     * One breakdown report.
     *
     * @param numberLabel  for example {@code FR-000042}
     * @param status       follows the work order (US-06.3)
     * @param investigation OPEN when an investigation still keeps the report from closing (FR-05, US-10.2)
     * @param investigationRef the investigation covering the report; empty when none does
     * @param reported     the ratings as the reporter entered them
     * @param ratings      the ratings that apply: as reported, or as the maintenance manager corrected them
     * @param confirmedBy  the maintenance manager who last confirmed or corrected the ratings; empty until then
     * @param workOrder    the corrective work order created for the report
     */
    record FailureReportResponse(UUID id, long number, String numberLabel, EquipmentReference equipment,
            ComponentReference component, Instant failedAt, String symptoms, boolean equipmentStopped,
            FailureCategory category, FailureReportStatus status, InvestigationState investigation,
            InvestigationReference investigationRef, RatingsResponse reported, RatingsResponse ratings,
            PersonReference reportedBy, PersonReference confirmedBy, Instant confirmedAt,
            WorkOrderReference workOrder, Instant createdAt, Instant updatedAt, long version) {

        static FailureReportResponse of(ReportView view) {
            FailureReport report = view.report();
            return new FailureReportResponse(report.getId(), report.getNumber(),
                    FailureReport.formatNumber(report.getNumber()), EquipmentReference.of(view.equipment()),
                    ComponentReference.of(view.component()), report.getFailedAt(), report.getSymptoms(),
                    report.isEquipmentStopped(), report.getCategory(), report.getStatus(), view.investigation(),
                    InvestigationReference.of(view.coverage()), RatingsResponse.of(report.reportedRatings()), RatingsResponse.of(report.ratings()),
                    PersonReference.of(report.getReportedBy(), view.people()),
                    PersonReference.of(report.getAssessmentConfirmedBy(), view.people()),
                    report.getAssessmentConfirmedAt(), WorkOrderReference.of(view.workOrder()), report.getCreatedAt(),
                    report.getUpdatedAt(), report.getVersion());
        }
    }
}
