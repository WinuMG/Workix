package com.workix.maintenance.internal.domain;

import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Recurring preventive work on one piece of equipment (FR-03, US-08.1): every n days, weeks or months, or every
 * n operating hours (US-08.3), with a checklist that is copied into each work order. A cycle runs from its work order's creation (lead-time days before
 * the due date) to the order's closing, which sets the next due date. A schedule has at most one work order in its
 * current cycle. A paused schedule creates no work orders.
 */
@Entity
@Table(name = "maintenance_schedule")
public class MaintenanceSchedule extends OrganizationOwnedEntity {

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private UUID equipmentId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "maintenance_instructions", length = 4000)
    private String maintenanceInstructions;

    @Column(name = "interval_value", nullable = false)
    private int intervalValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "interval_unit", nullable = false, length = 10)
    private IntervalUnit intervalUnit;

    @Enumerated(EnumType.STRING)
    @Column(name = "due_basis", nullable = false, length = 10)
    private DueBasis dueBasis;

    @Column(name = "next_due_date", nullable = false)
    private LocalDate nextDueDate;

    /** Only for operating hours: due at these running hours; {@code nextDueDate} is when that is expected. */
    @Column(name = "next_due_hours", precision = 14, scale = 1)
    private BigDecimal nextDueHours;

    @Column(name = "last_completed_hours", precision = 14, scale = 1)
    private BigDecimal lastCompletedHours;

    @Column(name = "last_completed_on")
    private LocalDate lastCompletedOn;

    @Column(name = "lead_time_days", nullable = false)
    private int leadTimeDays;

    @Column(name = "grace_period_days", nullable = false)
    private int gracePeriodDays;

    @Column(name = "needs_line_shutdown", nullable = false)
    private boolean needsLineShutdown;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "current_work_order_id")
    private UUID currentWorkOrderId;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "schedule", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<MaintenanceScheduleTask> tasks = new ArrayList<>();

    protected MaintenanceSchedule() {
    }

    /** A new, active schedule. The caller checks that the equipment exists and is not retired. */
    public MaintenanceSchedule(UUID equipmentId, SchedulePlan plan, UUID createdBy) {
        this.equipmentId = Objects.requireNonNull(equipmentId, "equipmentId");
        this.createdBy = createdBy;
        this.active = true;
        apply(plan);
    }

    /** Changes what is planned. The equipment stays; an existing work order keeps what it was created with. */
    public void change(SchedulePlan plan) {
        apply(plan);
    }

    public void pause() {
        active = false;
    }

    /** The caller checks that the equipment is not retired. */
    public void resume() {
        active = true;
    }

    /** Whether the work order of this cycle should exist by {@code today}. */
    public boolean workOrderDue(LocalDate today) {
        return DueDates.workOrderDue(nextDueDate, leadTimeDays, today);
    }

    public LocalDate workOrderDate() {
        return DueDates.workOrderDate(nextDueDate, leadTimeDays);
    }

    /** Overdue: the due date plus the grace period has passed; the cycle's work is not done, or the date would move. */
    public boolean isOverdue(LocalDate today) {
        return DueDates.overdue(nextDueDate, gracePeriodDays, today);
    }

    /** Remembers the work order of the current cycle. */
    public void workOrderCreated(UUID workOrderId) {
        this.currentWorkOrderId = Objects.requireNonNull(workOrderId, "workOrderId");
    }

    /**
     * The current cycle's work order was closed: the next due date is calculated from the due basis and the cycle
     * ends. A closing of another order (an older one, or the same one announced again) changes nothing.
     *
     * @param completedOn the day the work was completed, in the factory's calendar
     * @return {@code false} when the order is not the current cycle's and nothing changed
     */
    public boolean completed(UUID workOrderId, LocalDate completedOn) {
        if (!isCurrentWorkOrder(workOrderId)) {
            return false;
        }
        nextDueDate = DueDates.next(dueBasis, intervalValue, intervalUnit, nextDueDate, completedOn);
        lastCompletedOn = completedOn;
        currentWorkOrderId = null;
        return true;
    }

    /** Whether closing {@code workOrderId} ends the current cycle. */
    public boolean isCurrentWorkOrder(UUID workOrderId) {
        return workOrderId != null && workOrderId.equals(currentWorkOrderId);
    }

    /** By operating hours instead of by calendar (US-08.3). */
    public boolean isByOperatingHours() {
        return intervalUnit == IntervalUnit.HOURS;
    }

    /**
     * Like {@link #completed}, for a schedule by operating hours: next due at the hours recorded at this completion
     * plus the interval. The caller then sets the {@link #expectDueOn expected date}.
     *
     * @param completedHours the running hours recorded at the completion
     */
    public void completedAtHours(LocalDate completedOn, BigDecimal completedHours) {
        nextDueHours = completedHours.add(BigDecimal.valueOf(intervalValue));
        lastCompletedHours = completedHours;
        lastCompletedOn = completedOn;
        currentWorkOrderId = null;
    }

    /** New readings or another average move the expected date; the hours at which it is due stay. */
    public void expectDueOn(LocalDate date) {
        if (!isByOperatingHours()) {
            throw new IllegalStateException("Only schedules by operating hours have an expected due date");
        }
        nextDueDate = Objects.requireNonNull(date, "date");
    }

    private void apply(SchedulePlan plan) {
        Objects.requireNonNull(plan, "plan");
        title = plan.title();
        maintenanceInstructions = plan.maintenanceInstructions();
        intervalValue = plan.intervalValue();
        intervalUnit = plan.intervalUnit();
        dueBasis = plan.dueBasis();
        nextDueDate = plan.nextDueDate();
        nextDueHours = plan.nextDueHours();
        if (!isByOperatingHours()) {
            lastCompletedHours = null;
        }
        leadTimeDays = plan.leadTimeDays();
        gracePeriodDays = plan.gracePeriodDays();
        needsLineShutdown = plan.needsLineShutdown();
        List<String> current = tasks.stream().map(MaintenanceScheduleTask::getDescription).toList();
        if (!current.equals(plan.tasks())) {
            tasks.clear();
            for (int position = 0; position < plan.tasks().size(); position++) {
                tasks.add(new MaintenanceScheduleTask(this, position, plan.tasks().get(position)));
            }
        }
    }

    public UUID getEquipmentId() {
        return equipmentId;
    }

    public String getTitle() {
        return title;
    }

    public String getMaintenanceInstructions() {
        return maintenanceInstructions;
    }

    public int getIntervalValue() {
        return intervalValue;
    }

    public IntervalUnit getIntervalUnit() {
        return intervalUnit;
    }

    public DueBasis getDueBasis() {
        return dueBasis;
    }

    public LocalDate getNextDueDate() {
        return nextDueDate;
    }

    public BigDecimal getNextDueHours() {
        return nextDueHours;
    }

    public BigDecimal getLastCompletedHours() {
        return lastCompletedHours;
    }

    public LocalDate getLastCompletedOn() {
        return lastCompletedOn;
    }

    public int getLeadTimeDays() {
        return leadTimeDays;
    }

    public int getGracePeriodDays() {
        return gracePeriodDays;
    }

    public boolean isNeedsLineShutdown() {
        return needsLineShutdown;
    }

    public boolean isActive() {
        return active;
    }

    public UUID getCurrentWorkOrderId() {
        return currentWorkOrderId;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public List<MaintenanceScheduleTask> getTasks() {
        return Collections.unmodifiableList(tasks);
    }

    /** The checklist as it is copied into a work order. */
    public List<String> taskDescriptions() {
        return tasks.stream().map(MaintenanceScheduleTask::getDescription).toList();
    }
}
