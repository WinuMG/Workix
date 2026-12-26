package com.workix.maintenance.internal.web;

import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;
import com.workix.maintenance.internal.domain.MaintenanceSchedule;
import com.workix.maintenance.internal.service.MaintenanceScheduleService.ScheduleInput;
import com.workix.maintenance.internal.service.MaintenanceScheduleService.ScheduleView;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Requests and responses of the maintenance schedule API (US-08.1, US-08.2). */
final class MaintenanceScheduleDtos {

    static final int MAX_TASKS = 50;

    private MaintenanceScheduleDtos() {
    }

    // --- Requests -----------------------------------------------------------------------------------------------

    /**
     * @param intervalValue   every n days, weeks or months (up to 999), or operating hours (up to 99999)
     * @param dueBasis        empty for FLOATING (completion + interval)
     * @param nextDueDate     the first due date; required, except for operating hours, where it is projected
     * @param nextDueReading  for operating hours: what the meter shows when the first cycle is due; empty for the
     *                        current reading plus the interval
     * @param leadTimeDays    empty for the organization's default (7)
     * @param gracePeriodDays empty for the organization's default (0)
     */
    record CreateScheduleRequest(
            @NotNull UUID equipmentId,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 4000) String maintenanceInstructions,
            @NotNull @Min(1) @Max(IntervalUnit.MAX_HOURS_INTERVAL) Integer intervalValue,
            @NotNull IntervalUnit intervalUnit,
            DueBasis dueBasis,
            LocalDate nextDueDate,
            @DecimalMin("0.0") @Digits(integer = 11, fraction = 1) BigDecimal nextDueReading,
            @Min(0) @Max(365) Integer leadTimeDays,
            @Min(0) @Max(365) Integer gracePeriodDays,
            Boolean needsLineShutdown,
            @Size(max = MAX_TASKS) List<@NotNull @Size(max = 500) String> tasks) {

        ScheduleInput toInput() {
            return new ScheduleInput(title, maintenanceInstructions, intervalValue, intervalUnit, dueBasis,
                    nextDueDate, nextDueReading, leadTimeDays, gracePeriodDays, Boolean.TRUE.equals(needsLineShutdown), tasks);
        }
    }

    /** The whole plan again, with the version the manager saw. The equipment cannot change. */
    record UpdateScheduleRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 4000) String maintenanceInstructions,
            @NotNull @Min(1) @Max(IntervalUnit.MAX_HOURS_INTERVAL) Integer intervalValue,
            @NotNull IntervalUnit intervalUnit,
            DueBasis dueBasis,
            LocalDate nextDueDate,
            @DecimalMin("0.0") @Digits(integer = 11, fraction = 1) BigDecimal nextDueReading,
            @Min(0) @Max(365) Integer leadTimeDays,
            @Min(0) @Max(365) Integer gracePeriodDays,
            Boolean needsLineShutdown,
            @Size(max = MAX_TASKS) List<@NotNull @Size(max = 500) String> tasks,
            @NotNull Long version) {

        ScheduleInput toInput() {
            return new ScheduleInput(title, maintenanceInstructions, intervalValue, intervalUnit, dueBasis,
                    nextDueDate, nextDueReading, leadTimeDays, gracePeriodDays, Boolean.TRUE.equals(needsLineShutdown), tasks);
        }
    }

    record VersionRequest(@NotNull Long version) {
    }

    // --- Responses ----------------------------------------------------------------------------------------------

    /**
     * Where a schedule's current cycle stands.
     * <ul>
     *   <li>{@code UPCOMING}: its work order is not due to be created yet</li>
     *   <li>{@code DUE_SOON}: within the lead time; the work order exists or is created at the next run</li>
     *   <li>{@code DUE}: the due date has come, still within the grace period</li>
     *   <li>{@code OVERDUE}: the due date plus the grace period has passed and the work is not done</li>
     *   <li>{@code PAUSED}: the schedule creates no work orders</li>
     * </ul>
     */
    enum DueState { UPCOMING, DUE_SOON, DUE, OVERDUE, PAUSED }

    record EquipmentReference(UUID id, String assetCode, String name, EquipmentStatus status) {

        static EquipmentReference of(EquipmentSummary equipment) {
            return equipment == null ? null : new EquipmentReference(equipment.id(), equipment.assetCode(),
                    equipment.name(), equipment.status());
        }
    }

    record WorkOrderReference(UUID id, String numberLabel, WorkOrderStatus status, WorkOrderPriority priority) {

        static WorkOrderReference of(WorkOrderSummary order) {
            return order == null ? null
                    : new WorkOrderReference(order.id(), order.numberLabel(), order.status(), order.priority());
        }
    }

    record TaskResponse(int position, String description) {
    }

    /**
     * @param nextDueDate      for operating hours the expected day, from the average daily usage of the last 30 days
     * @param nextDueReading   for operating hours: what the meter shows when the cycle is due; otherwise empty
     * @param currentReading   for operating hours: the newest meter reading
     * @param remainingHours   for operating hours: hours until it is due, negative when they are over
     * @param workOrderDate    the day the work order is created: the due date minus the lead time
     * @param overdueDays      days since the grace period ended; 0 unless overdue
     * @param currentWorkOrder the work order of the current cycle; empty when it has none yet
     */
    record ScheduleResponse(UUID id, EquipmentReference equipment, String title, String maintenanceInstructions,
            int intervalValue, IntervalUnit intervalUnit, DueBasis dueBasis, LocalDate nextDueDate,
            BigDecimal nextDueReading, BigDecimal currentReading, BigDecimal remainingHours, LocalDate workOrderDate, LocalDate lastCompletedOn, int leadTimeDays, int gracePeriodDays,
            boolean needsLineShutdown, boolean active, DueState dueState, long overdueDays,
            WorkOrderReference currentWorkOrder, List<TaskResponse> tasks, Instant createdAt, Instant updatedAt,
            long version) {

        static ScheduleResponse of(ScheduleView view) {
            MaintenanceSchedule schedule = view.schedule();
            LocalDate today = view.today();
            boolean overdue = schedule.isActive() && schedule.isOverdue(today);
            return new ScheduleResponse(schedule.getId(), EquipmentReference.of(view.equipment()),
                    schedule.getTitle(), schedule.getMaintenanceInstructions(), schedule.getIntervalValue(),
                    schedule.getIntervalUnit(), schedule.getDueBasis(), schedule.getNextDueDate(),
                    view.nextDueReading(), view.meter() == null ? null : view.meter().reading(), view.remainingHours(),
                    schedule.workOrderDate(), schedule.getLastCompletedOn(), schedule.getLeadTimeDays(),
                    schedule.getGracePeriodDays(), schedule.isNeedsLineShutdown(), schedule.isActive(),
                    dueState(schedule, today), overdue
                            ? today.toEpochDay() - schedule.getNextDueDate().plusDays(schedule.getGracePeriodDays())
                            .toEpochDay()
                            : 0,
                    WorkOrderReference.of(view.currentWorkOrder()),
                    schedule.getTasks().stream()
                            .map(task -> new TaskResponse(task.getPosition(), task.getDescription())).toList(),
                    schedule.getCreatedAt(), schedule.getUpdatedAt(), schedule.getVersion());
        }

        static DueState dueState(MaintenanceSchedule schedule, LocalDate today) {
            if (!schedule.isActive()) {
                return DueState.PAUSED;
            }
            if (schedule.isOverdue(today)) {
                return DueState.OVERDUE;
            }
            if (!today.isBefore(schedule.getNextDueDate())) {
                return DueState.DUE;
            }
            return schedule.workOrderDue(today) ? DueState.DUE_SOON : DueState.UPCOMING;
        }
    }
}
