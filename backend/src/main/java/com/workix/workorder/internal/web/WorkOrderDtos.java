package com.workix.workorder.internal.web;

import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderSource;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import com.workix.workorder.internal.domain.HistoryAction;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderPlan;
import com.workix.workorder.internal.domain.WorkOrderStatusHistory;
import com.workix.workorder.internal.domain.WorkOrderTask;
import com.workix.workorder.internal.service.WorkOrderService.Assignment;
import com.workix.workorder.internal.service.WorkOrderService.WorkOrderInput;
import com.workix.workorder.internal.service.WorkOrderService.WorkOrderView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Request and response bodies of the work order API (US-05.1). */
final class WorkOrderDtos {

    private WorkOrderDtos() {
    }

    static final int MAX_TASKS = 50;
    static final int MAX_HELPERS = 10;

    // --- Requests -----------------------------------------------------------------------------------------------

    /**
     * A work order a maintenance manager creates by hand ({@code source} MANUAL). It is OPEN, or ASSIGNED when
     * {@code assignment} is given.
     *
     * @param maintenanceInstructions how to do the work (safety steps, tools, references)
     * @param tasks                   the task checklist, in order; blank lines are ignored
     * @param assignment              the technicians to assign straight away; empty leaves the order OPEN
     */
    record CreateWorkOrderRequest(
            @NotNull UUID equipmentId,
            @NotNull WorkOrderType type,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description,
            @Size(max = 4000) String maintenanceInstructions,
            @NotNull WorkOrderPriority priority,
            LocalDate dueDate,
            @Size(max = MAX_TASKS) List<@NotNull @Size(max = 500) String> tasks,
            @Valid AssignmentRequest assignment) {

        WorkOrderInput toInput() {
            return new WorkOrderInput(equipmentId, type,
                    new WorkOrderPlan(title, description, maintenanceInstructions, priority, dueDate, tasks),
                    assignment == null ? null : assignment.toAssignment());
        }
    }

    /**
     * Replaces the whole plan of an OPEN or ASSIGNED order; the equipment and type do not change.
     *
     * @param tasks the complete checklist after the change; empty or missing clears it
     */
    record UpdateWorkOrderRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description,
            @Size(max = 4000) String maintenanceInstructions,
            @NotNull WorkOrderPriority priority,
            LocalDate dueDate,
            @Size(max = MAX_TASKS) List<@NotNull @Size(max = 500) String> tasks,
            @NotNull Long version) {

        WorkOrderPlan toPlan() {
            return new WorkOrderPlan(title, description, maintenanceInstructions, priority, dueDate, tasks);
        }
    }

    /** @param helperIds the helpers; empty for none */
    record AssignmentRequest(@NotNull UUID leadTechnicianId,
            @Size(max = MAX_HELPERS) List<@NotNull UUID> helperIds) {

        Assignment toAssignment() {
            return new Assignment(leadTechnicianId, helperIds);
        }
    }

    /**
     * Assigns an OPEN order or reassigns an ASSIGNED, IN_PROGRESS or ON_HOLD one.
     *
     * @param helperIds the complete list of helpers after the change; empty for none
     * @param reason    optional, kept in the status history (for example "Ravi is on leave")
     */
    record AssignWorkOrderRequest(
            @NotNull UUID leadTechnicianId,
            @Size(max = MAX_HELPERS) List<@NotNull UUID> helperIds,
            @Size(max = 500) String reason,
            @NotNull Long version) {

        List<UUID> helpers() {
            return helperIds == null ? List.of() : helperIds;
        }
    }

    // --- Responses ----------------------------------------------------------------------------------------------

    record EquipmentReference(UUID id, String assetCode, String name, EquipmentStatus status) {

        static EquipmentReference of(EquipmentSummary equipment) {
            return equipment == null ? null : new EquipmentReference(equipment.id(), equipment.assetCode(),
                    equipment.name(), equipment.status());
        }
    }

    /** @param active deactivated users stay visible on the work they did */
    record PersonReference(UUID id, String fullName, boolean active) {

        static PersonReference of(UUID id, Map<UUID, UserSummary> people) {
            if (id == null) {
                return null;
            }
            UserSummary person = people.get(id);
            return person == null ? new PersonReference(id, null, false)
                    : new PersonReference(id, person.fullName(), person.active());
        }

        static List<PersonReference> all(Collection<UUID> ids, Map<UUID, UserSummary> people) {
            return ids.stream().map(id -> of(id, people)).toList();
        }
    }

    /**
     * A row of the work order list.
     *
     * @param numberLabel   the number as people use it, for example {@code WO-000042}
     * @param priorityScore calculated by the priority engine; empty until it has scored the order
     */
    record WorkOrderSummaryResponse(UUID id, long number, String numberLabel, String title, WorkOrderType type,
            WorkOrderSource source, WorkOrderStatus status, WorkOrderPriority priority, BigDecimal priorityScore,
            LocalDate dueDate, EquipmentReference equipment, PersonReference leadTechnician, Instant createdAt,
            Instant updatedAt, long version) {

        static WorkOrderSummaryResponse of(WorkOrderView view) {
            WorkOrder order = view.workOrder();
            return new WorkOrderSummaryResponse(order.getId(), order.getNumber(),
                    WorkOrder.formatNumber(order.getNumber()), order.getTitle(), order.getType(), order.getSource(),
                    order.getStatus(), order.getPriority(), order.getPriorityScore(), order.getDueDate(),
                    EquipmentReference.of(view.equipment()),
                    PersonReference.of(order.getLeadTechnicianId(), view.people()), order.getCreatedAt(),
                    order.getUpdatedAt(), order.getVersion());
        }
    }

    /** @param result DONE, NOT_DONE or NOT_APPLICABLE once the task was checked; empty until then */
    record TaskResponse(UUID id, int position, String description, String result, String resultNote,
            Instant completedAt) {

        static TaskResponse of(WorkOrderTask task) {
            return new TaskResponse(task.getId(), task.getPosition(), task.getDescription(), task.getResult(),
                    task.getResultNote(), task.getCompletedAt());
        }
    }

    /**
     * One status history entry.
     *
     * @param previousLeadTechnician the lead that was replaced, on a reassignment that changed the lead
     * @param helpers                the helpers after the change
     * @param changedBy              empty when the system made the change
     */
    record HistoryResponse(UUID id, int sequence, HistoryAction action, WorkOrderStatus fromStatus,
            WorkOrderStatus toStatus, String reason, PersonReference changedBy, PersonReference leadTechnician,
            PersonReference previousLeadTechnician, List<PersonReference> helpers, Instant at) {

        static HistoryResponse of(WorkOrderStatusHistory entry, Map<UUID, UserSummary> people) {
            return new HistoryResponse(entry.getId(), entry.getSequence(), entry.getAction(), entry.getFromStatus(),
                    entry.getToStatus(), entry.getReason(), PersonReference.of(entry.getChangedBy(), people),
                    PersonReference.of(entry.getLeadTechnicianId(), people),
                    PersonReference.of(entry.getPreviousLeadTechnicianId(), people),
                    PersonReference.all(entry.getHelperIds(), people), entry.getCreatedAt());
        }
    }

    /**
     * One work order with its plan, technicians and history.
     *
     * @param failureReportId the breakdown report it was created for, if any
     * @param scheduleId      the preventive schedule that created it, if any
     * @param createdBy       empty when the system created it
     * @param helpers         the helpers currently on the order
     */
    record WorkOrderResponse(UUID id, long number, String numberLabel, String title, String description,
            String maintenanceInstructions, WorkOrderType type, WorkOrderSource source, UUID failureReportId,
            UUID scheduleId, WorkOrderStatus status, WorkOrderPriority priority, BigDecimal priorityScore,
            LocalDate dueDate, EquipmentReference equipment, PersonReference leadTechnician,
            List<PersonReference> helpers, List<TaskResponse> tasks, List<HistoryResponse> history,
            PersonReference createdBy, Instant createdAt, Instant updatedAt, long version) {

        static WorkOrderResponse of(WorkOrderView view) {
            WorkOrder order = view.workOrder();
            Map<UUID, UserSummary> people = view.people();
            List<UUID> helpers = order.getHelperIds();
            return new WorkOrderResponse(order.getId(), order.getNumber(), WorkOrder.formatNumber(order.getNumber()),
                    order.getTitle(), order.getDescription(), order.getMaintenanceInstructions(), order.getType(),
                    order.getSource(), order.getFailureReportId(), order.getScheduleId(), order.getStatus(),
                    order.getPriority(), order.getPriorityScore(), order.getDueDate(),
                    EquipmentReference.of(view.equipment()),
                    PersonReference.of(order.getLeadTechnicianId(), people), PersonReference.all(helpers, people),
                    order.getTasks().stream().map(TaskResponse::of).toList(),
                    order.getHistory().stream().map(entry -> HistoryResponse.of(entry, people)).toList(),
                    PersonReference.of(order.getCreatedBy(), people), order.getCreatedAt(), order.getUpdatedAt(),
                    order.getVersion());
        }
    }

    /** Someone a work order can be assigned to; the email tells apart people with the same name. */
    record TechnicianResponse(UUID id, String fullName, String email) {

        static TechnicianResponse of(UserSummary user) {
            return new TechnicianResponse(user.id(), user.fullName(), user.email());
        }
    }
}
