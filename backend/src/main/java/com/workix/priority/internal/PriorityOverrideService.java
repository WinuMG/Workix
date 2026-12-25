package com.workix.priority.internal;

import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityErrorCode;
import com.workix.priority.PriorityOverridden;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.workorder.WorkOrderPriorities;
import com.workix.workorder.WorkOrderPriorities.PriorityState;
import com.workix.workorder.WorkOrderPriority;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Priority overrides (US-07.2, sub-task 07.2.1): a maintenance manager sets a work order's priority class instead of
 * the calculated one, with a written reason, never below the minimum the safety rating forces. The override survives
 * recalculation: new calculations are still stored and their score is shown next to it. Removing the override brings
 * back the latest calculated priority. Every override and removal is stored and audited. Only orders the engine has
 * calculated can be overridden; a priority set by hand is changed in the work order's plan.
 * <p>
 * Who may override is checked by the caller ({@code PRIORITY_OVERRIDE}).
 */
@Service
class PriorityOverrideService {

    private final PriorityAssessmentRepository assessments;
    private final PriorityOverrideRepository overrides;
    private final PriorityWeightSetRepository locks;
    private final WorkOrderPriorities workOrders;
    private final CurrentUserProvider currentUser;
    private final UserDirectory users;
    private final ApplicationEventPublisher events;

    PriorityOverrideService(PriorityAssessmentRepository assessments, PriorityOverrideRepository overrides,
            PriorityWeightSetRepository locks, WorkOrderPriorities workOrders, CurrentUserProvider currentUser,
            UserDirectory users, ApplicationEventPublisher events) {
        this.assessments = assessments;
        this.overrides = overrides;
        this.locks = locks;
        this.workOrders = workOrders;
        this.currentUser = currentUser;
        this.users = users;
        this.events = events;
    }

    /**
     * How a work order's priority came about.
     *
     * @param order       the order's priority as it is now
     * @param calculation the latest calculation; {@code null} when the priority was set by hand
     * @param override    the override that applies; {@code null} when there is none
     */
    record PriorityBreakdown(PriorityState order, CalculatedPriority calculation, ActiveOverride override) {
    }

    /** A stored calculation with the weights it used and why it was made. */
    record CalculatedPriority(PriorityCalculation result, PriorityWeights weights, AssessmentCause cause,
            Instant calculatedAt) {

        static CalculatedPriority of(PriorityAssessment assessment) {
            return new CalculatedPriority(assessment.calculation(), assessment.getWeightSet().weights(),
                    assessment.getCause(), assessment.getCreatedAt());
        }
    }

    /** @param overriddenBy {@code null} only if the user can no longer be found */
    record ActiveOverride(WorkOrderPriority priority, String reason, UUID overriddenById, UserSummary overriddenBy,
            Instant overriddenAt) {
    }

    /** @throws NotFoundException when the order does not exist in the organization */
    @Transactional(readOnly = true)
    public PriorityBreakdown breakdown(UUID workOrderId) {
        PriorityState order = requireOrder(workOrderId);
        return new PriorityBreakdown(order,
                assessments.findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrderId)
                        .map(CalculatedPriority::of)
                        .orElse(null),
                overrides.findActive(workOrderId).map(this::active).orElse(null));
    }

    /**
     * Overrides the calculated priority. Setting another override replaces the current one.
     *
     * @param version the order's version the manager saw
     * @throws NotFoundException     when the order does not exist in the organization
     * @throws BusinessRuleException {@code PRIORITY_NOT_CALCULATED} or {@code OVERRIDE_BELOW_SAFETY_MINIMUM}
     */
    @Transactional
    public PriorityBreakdown override(UUID workOrderId, long version, WorkOrderPriority priority, String reason) {
        Objects.requireNonNull(priority, "priority");
        UUID by = currentUser.require().userId();
        PriorityEngineService.lockWorkOrder(locks, workOrderId);
        PriorityState before = requireOrder(workOrderId);
        PriorityAssessment latest = assessments.findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrderId)
                .orElseThrow(() -> new BusinessRuleException(PriorityErrorCode.PRIORITY_NOT_CALCULATED,
                        "The priority of " + before.numberLabel() + " was set by hand, not calculated; change it in "
                                + "the work order's plan instead."));
        WorkOrderPriority safetyMinimum = latest.calculation().safetyMinimum();
        if (safetyMinimum != null && priority.rank() < safetyMinimum.rank()) {
            throw new BusinessRuleException(PriorityErrorCode.OVERRIDE_BELOW_SAFETY_MINIMUM,
                    "The safety risk of " + before.numberLabel() + " requires at least " + safetyMinimum
                            + " priority.");
        }
        PriorityState after = workOrders.override(workOrderId, version, priority);
        PriorityOverride saved = overrides.saveAndFlush(
                PriorityOverride.set(workOrderId, latest.getId(), priority, before.priority(), reason, by));
        publish(saved, after, latest, by);
        return new PriorityBreakdown(after, CalculatedPriority.of(latest), active(saved));
    }

    /**
     * Removes the override: the latest calculated priority applies again.
     *
     * @param reason optional
     * @throws NotFoundException     when the order does not exist in the organization
     * @throws BusinessRuleException {@code PRIORITY_NOT_OVERRIDDEN} when there is no override
     */
    @Transactional
    public PriorityBreakdown removeOverride(UUID workOrderId, long version, String reason) {
        UUID by = currentUser.require().userId();
        PriorityEngineService.lockWorkOrder(locks, workOrderId);
        PriorityState before = requireOrder(workOrderId);
        if (overrides.findActive(workOrderId).isEmpty()) {
            throw new BusinessRuleException(PriorityErrorCode.PRIORITY_NOT_OVERRIDDEN,
                    "The priority of " + before.numberLabel() + " is not overridden.");
        }
        // An override is only possible on a calculated order, so there is a calculation to go back to.
        PriorityAssessment latest = assessments.findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrderId)
                .orElseThrow();
        PriorityState after = workOrders.override(workOrderId, version, latest.getPriority());
        PriorityOverride saved = overrides.saveAndFlush(
                PriorityOverride.removed(workOrderId, latest.getId(), before.priority(), reason, by));
        publish(saved, after, latest, by);
        return new PriorityBreakdown(after, CalculatedPriority.of(latest), null);
    }

    private void publish(PriorityOverride saved, PriorityState after, PriorityAssessment latest, UUID by) {
        events.publishEvent(new PriorityOverridden(UUID.randomUUID(), saved.getOrganizationId(),
                saved.getWorkOrderId(), saved.getId(), saved.getPreviousPriority(), after.priority(),
                latest.getPriority(), latest.getScore(), !saved.isActive(), saved.getReason(), by));
    }

    private ActiveOverride active(PriorityOverride override) {
        UUID by = override.getOverriddenBy();
        return new ActiveOverride(override.getPriority(), override.getReason(), by,
                users.findUsers(List.of(by)).get(by), override.getCreatedAt());
    }

    private PriorityState requireOrder(UUID workOrderId) {
        return workOrders.find(workOrderId).orElseThrow(() -> NotFoundException.of("Work order", workOrderId));
    }
}
