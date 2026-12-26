package com.workix.priority.internal;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.internal.PriorityOverrideService.ActiveOverride;
import com.workix.priority.internal.PriorityOverrideService.CalculatedPriority;
import com.workix.priority.internal.PriorityOverrideService.PriorityBreakdown;
import com.workix.shared.web.ApiPaths;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A work order's priority (US-07.2): how it was calculated, factor by factor, and the manager's override.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/work-orders/{id}")
@Tag(name = "Work order priority", description = "Priority breakdown and manual override (US-07.2)")
class PriorityController {

    private final PriorityOverrideService priorities;

    PriorityController(PriorityOverrideService priorities) {
        this.priorities = priorities;
    }

    @GetMapping("/priority")
    @RequiresPermission(Permission.WORK_ORDER_READ)
    @Operation(summary = "How the priority came about", description = "The latest calculation with each factor's "
            + "rating, weight and contribution, the safety minimum, and the override that applies, if any. "
            + "`calculation` is empty when the priority was set by hand.")
    PriorityResponse get(@PathVariable UUID id) {
        return PriorityResponse.of(priorities.breakdown(id));
    }

    @PutMapping("/priority-override")
    @RequiresPermission(Permission.PRIORITY_OVERRIDE)
    @Operation(summary = "Override the calculated priority", description = "Sets the priority class with a reason. "
            + "Recalculations keep it and still store the new score. Never below the safety minimum "
            + "(422 OVERRIDE_BELOW_SAFETY_MINIMUM); only calculated orders (422 PRIORITY_NOT_CALCULATED); not on "
            + "finished orders (409).")
    PriorityResponse override(@PathVariable UUID id, @Valid @RequestBody OverrideRequest request) {
        return PriorityResponse.of(priorities.override(id, request.version(), request.priority(),
                request.reason()));
    }

    @DeleteMapping("/priority-override")
    @RequiresPermission(Permission.PRIORITY_OVERRIDE)
    @Operation(summary = "Remove the override", description = "The latest calculated priority applies again "
            + "(422 PRIORITY_NOT_OVERRIDDEN when there is no override).")
    PriorityResponse removeOverride(@PathVariable UUID id, @RequestParam long version) {
        return PriorityResponse.of(priorities.removeOverride(id, version, null));
    }

    /** @param version the work order's version the manager saw */
    record OverrideRequest(@NotNull WorkOrderPriority priority, @NotBlank @Size(max = 500) String reason,
            @NotNull Long version) {
    }

    /**
     * A work order's priority and how it came about.
     *
     * @param priority    the class the order has now: the override, or else the calculated one
     * @param overridden  whether a manager's override applies
     * @param version     the work order's version, for the next change
     * @param calculation the latest calculation; empty when the priority was set by hand
     * @param override    the override; empty when there is none
     */
    record PriorityResponse(UUID workOrderId, String numberLabel, WorkOrderStatus status, WorkOrderPriority priority,
            boolean overridden, long version, CalculationResponse calculation, OverrideResponse override) {

        static PriorityResponse of(PriorityBreakdown breakdown) {
            var order = breakdown.order();
            return new PriorityResponse(order.workOrderId(), order.numberLabel(), order.status(), order.priority(),
                    breakdown.override() != null, order.version(), CalculationResponse.of(breakdown.calculation()),
                    OverrideResponse.of(breakdown.override()));
        }
    }

    /**
     * @param score          the weighted sum, rounded half up to two decimals
     * @param scorePriority  the band of the score alone
     * @param safetyMinimum  the lowest class the safety rating allows; empty when it forces none
     * @param priority       the calculated class: the band, raised to the safety minimum
     * @param raisedBySafety whether the safety rule raised the class above the band
     * @param factors        in formula order: criticality, severity, impact, safety risk, urgency
     */
    record CalculationResponse(BigDecimal score, WorkOrderPriority scorePriority, WorkOrderPriority safetyMinimum,
            WorkOrderPriority priority, boolean raisedBySafety, String algorithmVersion, AssessmentCause cause,
            Instant calculatedAt, List<FactorResponse> factors) {

        static CalculationResponse of(CalculatedPriority calculated) {
            if (calculated == null) {
                return null;
            }
            PriorityCalculation result = calculated.result();
            PriorityWeights weights = calculated.weights();
            var ratings = result.factors();
            var contributions = result.contributions();
            return new CalculationResponse(result.score(), result.scorePriority(), result.safetyMinimum(),
                    result.priority(), result.raisedBySafety(), result.algorithmVersion(), calculated.cause(),
                    calculated.calculatedAt(), List.of(
                            new FactorResponse(Factor.CRITICALITY, ratings.criticality(), weights.criticality(),
                                    contributions.criticality()),
                            new FactorResponse(Factor.SEVERITY, ratings.severity(), weights.severity(),
                                    contributions.severity()),
                            new FactorResponse(Factor.IMPACT, ratings.impact(), weights.impact(),
                                    contributions.impact()),
                            new FactorResponse(Factor.SAFETY, ratings.safetyRisk(), weights.safety(),
                                    contributions.safety()),
                            new FactorResponse(Factor.URGENCY, ratings.urgency(), weights.urgency(),
                                    contributions.urgency())));
        }
    }

    /** The five factors of FR-07. */
    enum Factor { CRITICALITY, SEVERITY, IMPACT, SAFETY, URGENCY }

    /**
     * @param rating       1 to 5
     * @param weight       0.00 to 1.00
     * @param contribution weight × rating
     */
    record FactorResponse(Factor factor, int rating, BigDecimal weight, BigDecimal contribution) {
    }

    record OverrideResponse(WorkOrderPriority priority, String reason, PersonReference overriddenBy,
            Instant overriddenAt) {

        static OverrideResponse of(ActiveOverride override) {
            return override == null ? null : new OverrideResponse(override.priority(), override.reason(),
                    PersonReference.of(override.overriddenById(), override.overriddenBy()), override.overriddenAt());
        }
    }

    /** @param fullName empty only if the user can no longer be found */
    record PersonReference(UUID id, String fullName, boolean active) {

        static PersonReference of(UUID id, UserSummary person) {
            return person == null ? new PersonReference(id, null, false)
                    : new PersonReference(id, person.fullName(), person.active());
        }
    }
}
