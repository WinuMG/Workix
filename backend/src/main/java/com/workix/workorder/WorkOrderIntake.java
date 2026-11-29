package com.workix.workorder;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Creates work orders for other modules (FR-04): a corrective order for a reported breakdown (failure analysis,
 * FR-05) and a preventive order when a schedule becomes due (maintenance, FR-03). Call it inside the organization's
 * scope, for example from an {@code @ApplicationModuleListener} of the triggering event.
 * <p>
 * Both calls are idempotent, so an event that is delivered twice creates one order. Both reject unknown and retired
 * equipment with a {@link com.workix.shared.error.BusinessRuleException} ({@link WorkOrderErrorCode#UNKNOWN_EQUIPMENT},
 * {@link WorkOrderErrorCode#EQUIPMENT_RETIRED}).
 */
public interface WorkOrderIntake {

    /**
     * The corrective work order of a breakdown report: created on the first call, the same one afterwards.
     *
     * @return the work order's id
     */
    UUID createCorrective(BreakdownOrder order);

    /**
     * A preventive work order for a schedule. A schedule has at most one unfinished order (specification 10.3):
     * while it has one, that order's id is returned and nothing is created.
     *
     * @return the work order's id
     */
    UUID createPreventive(PreventiveOrder order);

    /**
     * The order is created by the system ({@code createdBy} empty); the failure report keeps who reported it.
     *
     * @param title at most 200 characters
     */
    record BreakdownOrder(UUID failureReportId, UUID equipmentId, String title, String description,
            WorkOrderPriority priority) {
    }

    /**
     * @param title at most 200 characters
     * @param tasks the schedule's checklist, copied into the order (FR-03); at most 500 characters each
     */
    record PreventiveOrder(UUID scheduleId, UUID equipmentId, String title, String maintenanceInstructions,
            WorkOrderPriority priority, LocalDate dueDate, List<String> tasks) {

        public PreventiveOrder {
            tasks = tasks == null ? List.of() : List.copyOf(tasks);
        }
    }
}
