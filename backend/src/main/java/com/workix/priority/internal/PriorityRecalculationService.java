package com.workix.priority.internal;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentStatus;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityFactors;
import com.workix.priority.Urgency;
import com.workix.workorder.UnfinishedWorkOrders;
import com.workix.workorder.UnfinishedWorkOrders.UnfinishedWorkOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Recalculates the priority of unfinished work orders when an input changes without anyone editing the order
 * (US-07.1, sub-task 07.1.4): the equipment stops or restarts, its criticality changes, or a due date comes close or
 * passes. Severity, impact and safety risk are kept from the order's latest calculation; only the changed rating is
 * worked out again. An order is recalculated only when a rating really changed, so running twice for the same change
 * (events are delivered at least once) stores nothing new. Orders that were never calculated (their priority was
 * set by hand) are left alone.
 * <p>
 * Whether the equipment is stopped (urgency 5) is taken from the equipment's status when it changes. Otherwise it is
 * kept from the latest calculation: a breakdown report can say the machine stopped before the equipment record does.
 * Call it inside the organization's scope.
 */
@Service
class PriorityRecalculationService {

    private static final Logger log = LoggerFactory.getLogger(PriorityRecalculationService.class);

    /** Statuses in which the equipment produces nothing, so its orders get the highest urgency. */
    static final Set<EquipmentStatus> STOPPED = Set.of(EquipmentStatus.STOPPED, EquipmentStatus.UNDER_MAINTENANCE);

    /** Urgency stops changing more than this many days before the due date (FR-07: "due in more than 7 days"). */
    static final int URGENCY_HORIZON_DAYS = 7;

    private static final int STOPPED_URGENCY = 5;

    private final PriorityAssessmentRepository assessments;
    private final PriorityEngine engine;
    private final UnfinishedWorkOrders workOrders;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    PriorityRecalculationService(PriorityAssessmentRepository assessments, PriorityEngine engine,
            UnfinishedWorkOrders workOrders, OrganizationSettingsLookup settings, Clock clock) {
        this.assessments = assessments;
        this.engine = engine;
        this.workOrders = workOrders;
        this.settings = settings;
        this.clock = clock;
    }

    /** @return how many orders got a new priority calculation */
    @Transactional
    public int equipmentStatusChanged(UUID equipmentId, EquipmentStatus newStatus) {
        boolean stopped = STOPPED.contains(newStatus);
        LocalDate today = today();
        return recalculate(workOrders.forEquipment(equipmentId), AssessmentCause.EQUIPMENT_STATUS_CHANGED,
                (order, latest) -> withRatings(latest, latest.criticality(), urgency(order, stopped, today)));
    }

    /** @return how many orders got a new priority calculation */
    @Transactional
    public int criticalityChanged(UUID equipmentId, Criticality newCriticality) {
        int criticality = newCriticality.priorityRating();
        return recalculate(workOrders.forEquipment(equipmentId), AssessmentCause.CRITICALITY_CHANGED,
                (order, latest) -> withRatings(latest, criticality, latest.urgency()));
    }

    /**
     * The daily check: orders due within {@value #URGENCY_HORIZON_DAYS} days or overdue, whose urgency changes as
     * the days pass.
     *
     * @return how many orders got a new priority calculation
     */
    @Transactional
    public int dueDatesApproached() {
        LocalDate today = today();
        return recalculate(workOrders.dueOnOrBefore(today.plusDays(URGENCY_HORIZON_DAYS)),
                AssessmentCause.DUE_DATE_APPROACHED,
                (order, latest) -> withRatings(latest, latest.criticality(),
                        urgency(order, latest.urgency() == STOPPED_URGENCY, today)));
    }

    private int recalculate(List<UnfinishedWorkOrder> orders, AssessmentCause cause, NewFactors newFactors) {
        int recalculated = 0;
        for (UnfinishedWorkOrder order : orders) {
            PriorityFactors latest = assessments.findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(order.id())
                    .map(PriorityAssessment::factors)
                    .orElse(null);
            if (latest == null) {
                continue;
            }
            PriorityFactors factors = newFactors.of(order, latest);
            if (!factors.equals(latest)) {
                engine.assessWorkOrder(order.id(), factors, cause);
                recalculated++;
            }
        }
        if (recalculated > 0) {
            log.info("Recalculated the priority of {} work order(s) ({})", recalculated, cause);
        }
        return recalculated;
    }

    private static int urgency(UnfinishedWorkOrder order, boolean stopped, LocalDate today) {
        return Urgency.rating(order.type(), order.dueDate(), stopped, today);
    }

    private static PriorityFactors withRatings(PriorityFactors latest, int criticality, int urgency) {
        return new PriorityFactors(criticality, latest.severity(), latest.impact(), latest.safetyRisk(), urgency);
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), settings.timeZone());
    }

    @FunctionalInterface
    private interface NewFactors {
        PriorityFactors of(UnfinishedWorkOrder order, PriorityFactors latest);
    }
}
