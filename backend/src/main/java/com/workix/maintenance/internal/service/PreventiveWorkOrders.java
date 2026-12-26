package com.workix.maintenance.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.maintenance.MaintenanceErrorCode;
import com.workix.maintenance.internal.domain.MaintenanceSchedule;
import com.workix.maintenance.internal.domain.MaintenanceScheduleRepository;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityFactors;
import com.workix.priority.Urgency;
import com.workix.shared.error.BusinessRuleException;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderIntake;
import com.workix.workorder.WorkOrderIntake.PreventiveOrder;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Creates the work order of a schedule's current cycle (US-08.1 sub-task 08.1.3, US-08.2): the checklist and
 * instructions are copied, the due date is the schedule's, and the priority is calculated with the preventive
 * defaults of FR-07 (severity 1, impact 2 or 4 with a line shutdown, safety risk 1, urgency from the due date). Call it
 * with the schedule locked, inside a transaction and the organization's scope.
 */
@Component
class PreventiveWorkOrders {

    /** FR-07: preventive orders use severity 1 and safety risk 1. */
    static final int SEVERITY = 1;
    static final int SAFETY_RISK = 1;
    /** FR-07: preventive orders use impact 2, or 4 when the line must be shut down (US-08.2, sub-task 08.2.3). */
    static final int IMPACT = 2;
    static final int IMPACT_WITH_LINE_SHUTDOWN = 4;

    private final MaintenanceScheduleRepository schedules;
    private final EquipmentCatalog equipment;
    private final WorkOrderIntake intake;
    private final WorkOrderDirectory workOrders;
    private final PriorityEngine priorityEngine;

    PreventiveWorkOrders(MaintenanceScheduleRepository schedules, EquipmentCatalog equipment, WorkOrderIntake intake,
            WorkOrderDirectory workOrders, PriorityEngine priorityEngine) {
        this.schedules = schedules;
        this.equipment = equipment;
        this.intake = intake;
        this.workOrders = workOrders;
        this.priorityEngine = priorityEngine;
    }

    /**
     * Whether the current cycle already has its work order: one that is not cancelled. A completed or even closed
     * order still counts until its closing has moved the schedule on (specification 10.3: one open order per
     * schedule, and running twice creates no duplicates).
     */
    boolean hasWorkOrder(MaintenanceSchedule schedule) {
        UUID current = schedule.getCurrentWorkOrderId();
        return current != null && workOrders.find(current)
                .map(order -> order.status() != WorkOrderStatus.CANCELLED)
                .orElse(false);
    }

    /**
     * The equipment the schedule's orders are for, if it can still get maintenance work.
     *
     * @throws BusinessRuleException {@code UNKNOWN_EQUIPMENT} or {@code EQUIPMENT_RETIRED}
     */
    EquipmentSummary usableEquipment(UUID equipmentId) {
        EquipmentSummary machine = equipment.find(equipmentId).orElseThrow(() -> new BusinessRuleException(
                MaintenanceErrorCode.UNKNOWN_EQUIPMENT, "Equipment " + equipmentId + " was not found."));
        if (machine.retired()) {
            throw new BusinessRuleException(MaintenanceErrorCode.EQUIPMENT_RETIRED,
                    "Equipment " + machine.assetCode() + " is retired and cannot be scheduled.");
        }
        return machine;
    }

    /**
     * Creates the cycle's work order and stores its priority calculation. The caller checks {@link #hasWorkOrder}
     * and {@link #usableEquipment} first: a refusal inside would roll back the caller's whole transaction.
     *
     * @return the new work order's id
     */
    UUID create(MaintenanceSchedule schedule, EquipmentSummary machine, LocalDate today) {
        PriorityFactors factors = factors(schedule, machine, today);
        PriorityCalculation calculation = priorityEngine.calculate(factors);
        UUID workOrderId = intake.createPreventive(new PreventiveOrder(schedule.getId(), schedule.getEquipmentId(),
                schedule.getTitle(), schedule.getMaintenanceInstructions(), calculation.priority(),
                schedule.getNextDueDate(), schedule.taskDescriptions()));
        schedule.workOrderCreated(workOrderId);
        schedules.flush();
        priorityEngine.assessWorkOrder(workOrderId, factors, AssessmentCause.WORK_ORDER_CREATED);
        return workOrderId;
    }

    /** The FR-07 ratings of a preventive order: C from the equipment, S 1, I 2 (4 with a line shutdown), R 1, U. */
    static PriorityFactors factors(MaintenanceSchedule schedule, EquipmentSummary machine, LocalDate today) {
        return new PriorityFactors(machine.criticality().priorityRating(), SEVERITY,
                schedule.isNeedsLineShutdown() ? IMPACT_WITH_LINE_SHUTDOWN : IMPACT, SAFETY_RISK,
                Urgency.rating(WorkOrderType.PREVENTIVE, schedule.getNextDueDate(), false, today));
    }
}
