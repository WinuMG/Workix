package com.workix.workorder.internal.domain;

import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import com.workix.workorder.WorkOrderErrorCode;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderSource;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * An authorized unit of maintenance work on one piece of equipment (FR-04): what to do and how (instructions and a
 * task checklist), how urgent it is, and who does it (one lead technician and optional helpers). It owns its
 * checklist, its technicians and its status history; every status change and every change of technicians writes a
 * history entry.
 * <p>
 * US-05.1 covers creating, planning and (re)assigning. Starting, holding, completing, verifying and cancelling come
 * with US-05.2 and US-05.3.
 */
@Entity
@Table(name = "work_order")
public class WorkOrder extends OrganizationOwnedEntity {

    /** Statuses in which technicians can be changed: the work is assigned but not done yet. */
    private static final Set<WorkOrderStatus> REASSIGNABLE =
            Set.of(WorkOrderStatus.ASSIGNED, WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.ON_HOLD);

    /** Statuses in which the plan can still be changed: nobody has started the work. */
    private static final Set<WorkOrderStatus> PLANNABLE = Set.of(WorkOrderStatus.OPEN, WorkOrderStatus.ASSIGNED);

    @Column(name = "number", nullable = false, updatable = false)
    private long number;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", length = 2000)
    private String description;

    @Column(name = "maintenance_instructions", length = 4000)
    private String maintenanceInstructions;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private WorkOrderType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20, updatable = false)
    private WorkOrderSource source;

    @Column(name = "failure_report_id", updatable = false)
    private UUID failureReportId;

    @Column(name = "schedule_id", updatable = false)
    private UUID scheduleId;

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private UUID equipmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WorkOrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 10)
    private WorkOrderPriority priority;

    /** Calculated by the priority engine (US-07.1); {@code null} until then. */
    @Column(name = "priority_score", precision = 3, scale = 2)
    private BigDecimal priorityScore;

    /** Filled by the database from {@code priority}; only used to sort. */
    @Column(name = "priority_rank", insertable = false, updatable = false)
    private Short priorityRank;

    /** Filled by the database: the score, or 0 when there is none; only used to sort. */
    @Column(name = "priority_score_rank", precision = 3, scale = 2, insertable = false, updatable = false)
    private BigDecimal priorityScoreRank;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "lead_technician_id")
    private UUID leadTechnicianId;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "workOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<WorkOrderTask> tasks = new ArrayList<>();

    @OneToMany(mappedBy = "workOrder", cascade = CascadeType.PERSIST)
    @OrderBy("createdAt, id")
    private List<WorkOrderAssignment> assignments = new ArrayList<>();

    @OneToMany(mappedBy = "workOrder", cascade = CascadeType.PERSIST)
    @OrderBy("sequence")
    private List<WorkOrderStatusHistory> history = new ArrayList<>();

    protected WorkOrder() {
    }

    /**
     * A new, unassigned (OPEN) work order. A breakdown order refers to its failure report and is corrective; a
     * scheduled order refers to its schedule and is preventive; a manual order refers to neither.
     *
     * @param createdBy the user who created it; {@code null} when the system did
     */
    public WorkOrder(long number, WorkOrderType type, WorkOrderSource source, UUID failureReportId, UUID scheduleId,
            UUID equipmentId, WorkOrderPlan plan, UUID createdBy) {
        if (number <= 0) {
            throw new IllegalArgumentException("number must be positive");
        }
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(source, "source");
        if ((source == WorkOrderSource.BREAKDOWN) != (failureReportId != null)
                || (source == WorkOrderSource.SCHEDULE) != (scheduleId != null)
                || (source == WorkOrderSource.BREAKDOWN && type != WorkOrderType.CORRECTIVE)
                || (source == WorkOrderSource.SCHEDULE && type != WorkOrderType.PREVENTIVE)) {
            throw new IllegalArgumentException("A " + source + " work order cannot be " + type
                    + " with failure report " + failureReportId + " and schedule " + scheduleId);
        }
        this.number = number;
        this.type = type;
        this.source = source;
        this.failureReportId = failureReportId;
        this.scheduleId = scheduleId;
        this.equipmentId = Objects.requireNonNull(equipmentId, "equipmentId");
        this.createdBy = createdBy;
        this.status = WorkOrderStatus.OPEN;
        apply(plan);
        record(HistoryAction.CREATED, null, null, createdBy, null);
    }

    /** {@code WO-000042}: how people refer to a work order. */
    public static String formatNumber(long number) {
        return String.format(Locale.ROOT, "WO-%06d", number);
    }

    /**
     * Changes what is planned. Only before the work starts (OPEN or ASSIGNED): afterwards the checklist carries
     * results and the instructions are what the technicians worked from.
     *
     * @throws InvalidStateTransitionException in any other status
     */
    public void changePlan(WorkOrderPlan plan) {
        if (!PLANNABLE.contains(status)) {
            throw new InvalidStateTransitionException("work order " + formatNumber(number), status,
                    "change the plan of");
        }
        apply(plan);
    }

    /**
     * Sets the lead technician and helpers (FR-04). On an OPEN order this is the first assignment and the order
     * becomes ASSIGNED. On an ASSIGNED, IN_PROGRESS or ON_HOLD order it is a reassignment and the status stays the
     * same. Technicians who stay on the order in the same role keep their assignment; the others are released.
     * Asking for the technicians the order already has changes nothing and writes no history.
     * <p>
     * The caller checks that the technicians exist, are active and may execute work orders.
     *
     * @param helperIds the complete list of helpers after the change (empty for none)
     * @param by        the user making the change; {@code null} for the system
     * @throws BusinessRuleException           {@code LEAD_ALSO_HELPER} when the lead is also listed as a helper
     * @throws InvalidStateTransitionException when the order is completed, closed or cancelled
     */
    public AssignmentChange assign(UUID leadId, Collection<UUID> helperIds, String reason, UUID by, Instant at) {
        Objects.requireNonNull(leadId, "leadId");
        Objects.requireNonNull(at, "at");
        Set<UUID> helpers = new LinkedHashSet<>(helperIds);
        if (helpers.contains(leadId)) {
            throw new BusinessRuleException(WorkOrderErrorCode.LEAD_ALSO_HELPER,
                    "The lead technician cannot also be a helper.");
        }
        WorkOrderStatus previousStatus = status;
        if (status == WorkOrderStatus.OPEN) {
            assignments.add(new WorkOrderAssignment(this, leadId, AssignmentRole.LEAD, by));
            helpers.forEach(helper -> assignments.add(new WorkOrderAssignment(this, helper, AssignmentRole.HELPER, by)));
            leadTechnicianId = leadId;
            status = WorkOrderStatus.ASSIGNED;
            record(HistoryAction.ASSIGNED, previousStatus, reason, by, null);
            Set<UUID> everyone = new LinkedHashSet<>(helpers);
            everyone.add(leadId);
            return new AssignmentChange(true, false, previousStatus, null, helpers, everyone);
        }
        checkAssignable();
        UUID previousLead = leadTechnicianId;
        Set<UUID> previousHelpers = new LinkedHashSet<>(getHelperIds());
        if (leadId.equals(previousLead) && helpers.equals(previousHelpers)) {
            return AssignmentChange.none(status, previousHelpers);
        }
        Set<UUID> before = new LinkedHashSet<>(previousHelpers);
        before.add(previousLead);
        for (WorkOrderAssignment assignment : assignments) {
            boolean stays = assignment.getRole() == AssignmentRole.LEAD
                    ? assignment.getTechnicianId().equals(leadId)
                    : helpers.contains(assignment.getTechnicianId());
            if (assignment.isActive() && !stays) {
                assignment.release(by, at);
            }
        }
        boolean leadChanged = !leadId.equals(previousLead);
        Set<UUID> newlyAssigned = new LinkedHashSet<>();
        if (leadChanged) {
            assignments.add(new WorkOrderAssignment(this, leadId, AssignmentRole.LEAD, by));
            newlyAssigned.add(leadId);
        }
        for (UUID helper : helpers) {
            if (!previousHelpers.contains(helper)) {
                assignments.add(new WorkOrderAssignment(this, helper, AssignmentRole.HELPER, by));
                if (!before.contains(helper)) {
                    newlyAssigned.add(helper);
                }
            }
        }
        leadTechnicianId = leadId;
        UUID replacedLead = leadChanged ? previousLead : null;
        record(HistoryAction.REASSIGNED, previousStatus, reason, by, replacedLead);
        return new AssignmentChange(true, true, previousStatus, replacedLead, helpers, newlyAssigned);
    }

    /**
     * Technicians can be assigned while the work is still to be done: OPEN (first assignment), ASSIGNED,
     * IN_PROGRESS and ON_HOLD (reassignment).
     *
     * @throws InvalidStateTransitionException when the order is completed, closed or cancelled
     */
    public void checkAssignable() {
        if (status != WorkOrderStatus.OPEN && !REASSIGNABLE.contains(status)) {
            throw new InvalidStateTransitionException("work order " + formatNumber(number), status,
                    "assign technicians to");
        }
    }

    /** The helpers currently on the order, in the order they were added. */
    public List<UUID> getHelperIds() {
        return assignments.stream()
                .filter(assignment -> assignment.isActive() && assignment.getRole() == AssignmentRole.HELPER)
                .map(WorkOrderAssignment::getTechnicianId)
                .toList();
    }

    private void apply(WorkOrderPlan plan) {
        Objects.requireNonNull(plan, "plan");
        title = plan.title();
        description = plan.description();
        maintenanceInstructions = plan.maintenanceInstructions();
        priority = plan.priority();
        dueDate = plan.dueDate();
        List<String> current = tasks.stream().map(WorkOrderTask::getDescription).toList();
        if (!current.equals(plan.tasks())) {
            tasks.clear();
            for (int position = 0; position < plan.tasks().size(); position++) {
                tasks.add(new WorkOrderTask(this, position, plan.tasks().get(position)));
            }
        }
    }

    private void record(HistoryAction action, WorkOrderStatus fromStatus, String reason, UUID by,
            UUID previousLead) {
        history.add(new WorkOrderStatusHistory(this, history.size() + 1, action, fromStatus, status, reason, by,
                leadTechnicianId, previousLead, getHelperIds()));
    }

    public long getNumber() {
        return number;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getMaintenanceInstructions() {
        return maintenanceInstructions;
    }

    public WorkOrderType getType() {
        return type;
    }

    public WorkOrderSource getSource() {
        return source;
    }

    public UUID getFailureReportId() {
        return failureReportId;
    }

    public UUID getScheduleId() {
        return scheduleId;
    }

    public UUID getEquipmentId() {
        return equipmentId;
    }

    public WorkOrderStatus getStatus() {
        return status;
    }

    public WorkOrderPriority getPriority() {
        return priority;
    }

    public BigDecimal getPriorityScore() {
        return priorityScore;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public UUID getLeadTechnicianId() {
        return leadTechnicianId;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public List<WorkOrderTask> getTasks() {
        return Collections.unmodifiableList(tasks);
    }

    public List<WorkOrderAssignment> getAssignments() {
        return Collections.unmodifiableList(assignments);
    }

    public List<WorkOrderStatusHistory> getHistory() {
        return Collections.unmodifiableList(history);
    }
}
