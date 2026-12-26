package com.workix.priority.internal;

import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityFactors;
import com.workix.priority.PriorityUpdated;
import com.workix.shared.tenant.TenantContext;
import com.workix.workorder.WorkOrderPriorities;
import com.workix.workorder.WorkOrderPriority;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
class PriorityEngineService implements PriorityEngine {

    private final PriorityWeightSetRepository weightSets;
    private final PriorityAssessmentRepository assessments;
    private final PriorityOverrideRepository overrides;
    private final OrganizationSettingsLookup settings;
    private final WorkOrderPriorities workOrders;
    private final ApplicationEventPublisher events;

    PriorityEngineService(PriorityWeightSetRepository weightSets, PriorityAssessmentRepository assessments,
            PriorityOverrideRepository overrides, OrganizationSettingsLookup settings,
            WorkOrderPriorities workOrders, ApplicationEventPublisher events) {
        this.weightSets = weightSets;
        this.assessments = assessments;
        this.overrides = overrides;
        this.settings = settings;
        this.workOrders = workOrders;
        this.events = events;
    }

    @Override
    @Transactional(readOnly = true)
    public PriorityCalculation calculate(PriorityFactors factors) {
        return PriorityCalculator.calculate(factors, settings.priorityWeights(), null);
    }

    @Override
    @Transactional
    public PriorityCalculation assessWorkOrder(UUID workOrderId, PriorityFactors factors, AssessmentCause cause) {
        Objects.requireNonNull(workOrderId, "workOrderId");
        PriorityWeightSet weightSet = currentWeightSet();
        PriorityCalculation calculation =
                PriorityCalculator.calculate(factors, weightSet.weights(), weightSet.getAlgorithmVersion());
        // An override and a recalculation of the same order wait for each other, so neither works from a stale view.
        lockWorkOrder(weightSets, workOrderId);
        WorkOrderPriority previous = assessments.findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrderId)
                .map(PriorityAssessment::getPriority)
                .orElse(null);
        // A manager's override survives recalculation (US-07.2); a higher safety minimum still raises it.
        WorkOrderPriority effective = overrides.findActive(workOrderId)
                .map(override -> atLeast(override.getPriority(), calculation.safetyMinimum()))
                .orElse(calculation.priority());
        // Set on the order first: an unknown order fails here with 404 before anything is stored.
        boolean applied = workOrders.applyCalculated(workOrderId, effective, calculation.score());
        PriorityAssessment assessment = assessments.saveAndFlush(
                new PriorityAssessment(workOrderId, weightSet, cause, calculation));
        events.publishEvent(new PriorityUpdated(UUID.randomUUID(), assessment.getOrganizationId(), workOrderId,
                assessment.getId(), previous, calculation.priority(), calculation.score(),
                calculation.algorithmVersion(), applied));
        return calculation;
    }

    /**
     * Holds a lock on one work order's priority until the transaction ends: calculations and overrides of the same
     * order take it before they read the latest calculation or override.
     */
    static void lockWorkOrder(PriorityWeightSetRepository locks, UUID workOrderId) {
        locks.lockUntilCommit("priority_work_order:" + workOrderId);
    }

    /** The higher of a priority and a minimum; no minimum leaves the priority as it is. */
    static WorkOrderPriority atLeast(WorkOrderPriority priority, WorkOrderPriority minimum) {
        return minimum != null && minimum.rank() > priority.rank() ? minimum : priority;
    }

    /**
     * The weight set matching the organization's current weights; a new version when they changed (FR-07: changing
     * the weights creates a new algorithm version). Taken under a lock so two first calculations cannot both create
     * one.
     */
    private PriorityWeightSet currentWeightSet() {
        PriorityWeights weights = settings.priorityWeights();
        String organization = TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("Priority calculations need an organization scope"))
                .toString();
        weightSets.lockUntilCommit("priority_weight_set:" + organization);
        return weightSets.findByCriticalityAndSeverityAndImpactAndSafetyAndUrgency(weights.criticality(),
                        weights.severity(), weights.impact(), weights.safety(), weights.urgency())
                .orElseGet(() -> weightSets.saveAndFlush(
                        new PriorityWeightSet(PriorityWeightSet.version(weightSets.count()), weights)));
    }
}
