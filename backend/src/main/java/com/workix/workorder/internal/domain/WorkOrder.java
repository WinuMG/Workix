package com.workix.workorder.internal.domain;

import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import com.workix.workorder.HoldReason;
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
import org.hibernate.annotations.OptimisticLock;

import java.math.BigDecimal;
import java.time.Duration;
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
 * Lifecycle (FR-04, figure 1): OPEN, ASSIGNED, IN_PROGRESS (to ON_HOLD and back), COMPLETED, CLOSED; CANCELLED from
 * OPEN, ASSIGNED or ON_HOLD; a rejected verification sends COMPLETED back to IN_PROGRESS. The time spent IN_PROGRESS
 * is added up as the actual duration. Who may make each change is checked by the caller.
 */
@Entity
@Table(name = "work_order")
public class WorkOrder extends OrganizationOwnedEntity {

    /** Statuses in which technicians can be changed: the work is assigned but not done yet. */
    private static final Set<WorkOrderStatus> REASSIGNABLE =
            Set.of(WorkOrderStatus.ASSIGNED, WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.ON_HOLD);

    /** Statuses in which the plan can still be changed: nobody has started the work. */
    private static final Set<WorkOrderStatus> PLANNABLE = Set.of(WorkOrderStatus.OPEN, WorkOrderStatus.ASSIGNED);

    private static final BigDecimal DAY_HOURS = BigDecimal.valueOf(24);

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

    @Column(name = "estimated_minutes")
    private Integer estimatedMinutes;

    /** When the work first started; kept through holds and rework. */
    @Column(name = "started_at")
    private Instant startedAt;

    /** Set while IN_PROGRESS: when the current stretch of work began. */
    @Column(name = "in_progress_since")
    private Instant inProgressSince;

    /** Time spent IN_PROGRESS in earlier stretches (holds excluded). */
    @Column(name = "worked_seconds", nullable = false)
    private long workedSeconds;

    @Enumerated(EnumType.STRING)
    @Column(name = "hold_reason", length = 30)
    private HoldReason holdReason;

    @Column(name = "hold_note", length = 500)
    private String holdNote;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "work_notes", length = 4000)
    private String workNotes;

    @Column(name = "parts_used", length = 2000)
    private String partsUsed;

    @Column(name = "verified_by")
    private UUID verifiedBy;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

    @OneToMany(mappedBy = "workOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<WorkOrderTask> tasks = new ArrayList<>();

    @OneToMany(mappedBy = "workOrder", cascade = CascadeType.PERSIST)
    @OrderBy("createdAt, id")
    private List<WorkOrderAssignment> assignments = new ArrayList<>();

    @OneToMany(mappedBy = "workOrder", cascade = CascadeType.PERSIST)
    @OrderBy("sequence")
    private List<WorkOrderStatusHistory> history = new ArrayList<>();

    /** Labor and notes do not change the order itself, so recording them does not make other users' copies stale. */
    @OneToMany(mappedBy = "workOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("workDate, createdAt")
    @OptimisticLock(excluded = true)
    private List<WorkOrderLabor> labor = new ArrayList<>();

    @OneToMany(mappedBy = "workOrder", cascade = CascadeType.PERSIST)
    @OrderBy("createdAt, id")
    @OptimisticLock(excluded = true)
    private List<WorkOrderNote> notes = new ArrayList<>();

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
        if (priorityScore != null && plan.priority() != priority) {
            throw new BusinessRuleException(WorkOrderErrorCode.PRIORITY_IS_CALCULATED,
                    "The priority of " + formatNumber(number) + " is calculated by the priority engine and can only "
                            + "be changed with a priority override.");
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

    // --- Execution (US-05.2) ------------------------------------------------------------------------------------

    /** ASSIGNED to IN_PROGRESS. The first start time is kept through holds and rework. */
    public void start(UUID by, Instant at) {
        Objects.requireNonNull(at, "at");
        WorkOrderStatus previous = requireStatus("start", WorkOrderStatus.ASSIGNED);
        status = WorkOrderStatus.IN_PROGRESS;
        if (startedAt == null) {
            startedAt = at;
        }
        inProgressSince = at;
        record(HistoryAction.STARTED, previous, null, by, null);
    }

    /**
     * IN_PROGRESS to ON_HOLD (FR-04: a hold reason is required).
     *
     * @throws BusinessRuleException {@code HOLD_NOTE_REQUIRED} when the reason is OTHER and there is no note
     */
    public void hold(HoldReason reason, String note, UUID by, Instant at) {
        Objects.requireNonNull(reason, "reason");
        String cleanNote = Text.blankToNull(note);
        WorkOrderStatus previous = requireStatus("put on hold", WorkOrderStatus.IN_PROGRESS);
        if (reason == HoldReason.OTHER && cleanNote == null) {
            throw new BusinessRuleException(WorkOrderErrorCode.HOLD_NOTE_REQUIRED, "Say why the work is on hold.");
        }
        stopClock(at);
        status = WorkOrderStatus.ON_HOLD;
        holdReason = reason;
        holdNote = cleanNote;
        record(HistoryAction.HELD, previous, cleanNote == null ? reason.label() : reason.label() + ": " + cleanNote,
                by, null);
    }

    /** ON_HOLD back to IN_PROGRESS. */
    public void resume(UUID by, Instant at) {
        Objects.requireNonNull(at, "at");
        WorkOrderStatus previous = requireStatus("resume", WorkOrderStatus.ON_HOLD);
        status = WorkOrderStatus.IN_PROGRESS;
        holdReason = null;
        holdNote = null;
        inProgressSince = at;
        record(HistoryAction.RESUMED, previous, null, by, null);
    }

    /**
     * Records the result of one checklist task while the work is in progress. A result can be changed until the work
     * is completed.
     *
     * @throws BusinessRuleException {@code UNKNOWN_TASK}, or {@code TASK_NOTE_REQUIRED} for NOT_DONE without a note
     */
    public WorkOrderTask recordTaskResult(UUID taskId, TaskResult result, String note, UUID by, Instant at) {
        Objects.requireNonNull(result, "result");
        requireStatus("check off tasks of", WorkOrderStatus.IN_PROGRESS);
        WorkOrderTask task = tasks.stream()
                .filter(item -> item.getId() != null && item.getId().equals(taskId))
                .findFirst()
                .orElseThrow(() -> new BusinessRuleException(WorkOrderErrorCode.UNKNOWN_TASK,
                        "Checklist task " + taskId + " is not part of " + formatNumber(number) + "."));
        if (result == TaskResult.NOT_DONE && Text.blankToNull(note) == null) {
            throw new BusinessRuleException(WorkOrderErrorCode.TASK_NOTE_REQUIRED,
                    "Say why the task '" + task.getDescription() + "' was not done.");
        }
        task.record(result, note, by, at);
        return task;
    }

    /**
     * IN_PROGRESS to COMPLETED (FR-04: work notes, parts used, labor hours and checklist results are required).
     *
     * @throws BusinessRuleException {@code CHECKLIST_INCOMPLETE} or {@code LABOR_MISSING}
     */
    public void complete(String workNotes, String partsUsed, UUID by, Instant at) {
        String notesText = requireText(workNotes, "workNotes");
        String partsText = requireText(partsUsed, "partsUsed");
        WorkOrderStatus previous = requireStatus("complete", WorkOrderStatus.IN_PROGRESS);
        long open = tasks.stream().filter(task -> !task.hasResult()).count();
        if (open > 0) {
            throw new BusinessRuleException(WorkOrderErrorCode.CHECKLIST_INCOMPLETE,
                    open + " of " + tasks.size() + " checklist tasks have no result yet.");
        }
        if (labor.isEmpty()) {
            throw new BusinessRuleException(WorkOrderErrorCode.LABOR_MISSING,
                    "Record the labor hours before completing the work.");
        }
        stopClock(at);
        status = WorkOrderStatus.COMPLETED;
        completedAt = at;
        this.workNotes = notesText;
        this.partsUsed = partsText;
        record(HistoryAction.COMPLETED, previous, null, by, null);
    }

    /**
     * Records labor hours for a technician who is or was on the order, while the work is in progress or on hold.
     *
     * @param today the organization's current date
     * @throws BusinessRuleException {@code LABOR_TECHNICIAN_NOT_ON_ORDER}, {@code LABOR_DATE_IN_FUTURE} or
     *                               {@code LABOR_DAY_EXCEEDED} (more than 24 hours on one day)
     */
    public WorkOrderLabor addLabor(UUID technicianId, LocalDate workDate, BigDecimal hours, String notes,
            UUID recordedBy, LocalDate today) {
        Objects.requireNonNull(workDate, "workDate");
        if (hours == null || hours.signum() <= 0 || hours.compareTo(DAY_HOURS) > 0) {
            throw new IllegalArgumentException("hours must be more than 0 and at most 24");
        }
        requireStatus("record labor on", WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.ON_HOLD);
        if (!wasOnOrder(technicianId)) {
            throw new BusinessRuleException(WorkOrderErrorCode.LABOR_TECHNICIAN_NOT_ON_ORDER,
                    "Labor can only be recorded for technicians who are or were on " + formatNumber(number) + ".");
        }
        if (workDate.isAfter(today)) {
            throw new BusinessRuleException(WorkOrderErrorCode.LABOR_DATE_IN_FUTURE,
                    "Labor cannot be recorded for a day that has not come yet.");
        }
        BigDecimal sameDay = labor.stream()
                .filter(entry -> entry.getTechnicianId().equals(technicianId) && entry.getWorkDate().equals(workDate))
                .map(WorkOrderLabor::getHours)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sameDay.add(hours).compareTo(DAY_HOURS) > 0) {
            throw new BusinessRuleException(WorkOrderErrorCode.LABOR_DAY_EXCEEDED,
                    "A technician cannot have more than 24 hours on one day ("
                            + sameDay.stripTrailingZeros().toPlainString() + " h already recorded).");
        }
        WorkOrderLabor entry = new WorkOrderLabor(this, technicianId, workDate, hours, notes, recordedBy);
        labor.add(entry);
        return entry;
    }

    /** Removes a labor entry entered by mistake, while the work is in progress or on hold. */
    public WorkOrderLabor removeLabor(UUID laborId) {
        requireStatus("change labor on", WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.ON_HOLD);
        WorkOrderLabor entry = findLabor(laborId);
        labor.remove(entry);
        return entry;
    }

    /** @throws BusinessRuleException {@code UNKNOWN_LABOR} when the entry is not on this order */
    public WorkOrderLabor findLabor(UUID laborId) {
        return labor.stream()
                .filter(item -> item.getId() != null && item.getId().equals(laborId))
                .findFirst()
                .orElseThrow(() -> new BusinessRuleException(WorkOrderErrorCode.UNKNOWN_LABOR,
                        "Labor entry " + laborId + " is not part of " + formatNumber(number) + "."));
    }

    /** A progress note; any time until the order is closed or cancelled. */
    public WorkOrderNote addNote(UUID authorId, String text) {
        if (status == WorkOrderStatus.CLOSED || status == WorkOrderStatus.CANCELLED) {
            throw new InvalidStateTransitionException("work order " + formatNumber(number), status, "add notes to");
        }
        WorkOrderNote note = new WorkOrderNote(this, authorId, text);
        notes.add(note);
        return note;
    }

    // --- Verification and cancellation (US-05.3) ----------------------------------------------------------------

    /** COMPLETED to CLOSED: the verification was accepted; records who verified and when (FR-04). */
    public void verify(UUID by, Instant at) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(at, "at");
        WorkOrderStatus previous = requireStatus("verify", WorkOrderStatus.COMPLETED);
        status = WorkOrderStatus.CLOSED;
        verifiedBy = by;
        verifiedAt = at;
        closedAt = at;
        record(HistoryAction.VERIFIED, previous, null, by, null);
    }

    /** COMPLETED back to IN_PROGRESS for rework: the verification was rejected (reason required). */
    public void reject(String reason, UUID by, Instant at) {
        String why = requireText(reason, "reason");
        Objects.requireNonNull(at, "at");
        WorkOrderStatus previous = requireStatus("reject", WorkOrderStatus.COMPLETED);
        status = WorkOrderStatus.IN_PROGRESS;
        completedAt = null;
        inProgressSince = at;
        record(HistoryAction.REJECTED, previous, why, by, null);
    }

    /**
     * Checks that the order can be cancelled: OPEN, ASSIGNED or ON_HOLD.
     *
     * @throws InvalidStateTransitionException in any other status
     */
    public void checkCancellable() {
        requireStatus("cancel", WorkOrderStatus.OPEN, WorkOrderStatus.ASSIGNED, WorkOrderStatus.ON_HOLD);
    }

    /** OPEN, ASSIGNED or ON_HOLD to CANCELLED (reason required). The caller checks the issued parts first. */
    public void cancel(String reason, UUID by, Instant at) {
        String why = requireText(reason, "reason");
        Objects.requireNonNull(at, "at");
        checkCancellable();
        WorkOrderStatus previous = status;
        status = WorkOrderStatus.CANCELLED;
        holdReason = null;
        holdNote = null;
        cancelledAt = at;
        cancellationReason = why;
        record(HistoryAction.CANCELLED, previous, why, by, null);
    }

    // --- Priority (FR-07) ---------------------------------------------------------------------------------------

    /**
     * The class and score the priority engine calculated. Finished orders keep theirs.
     *
     * @return {@code false} when the order is finished and nothing changed
     */
    public boolean applyCalculatedPriority(WorkOrderPriority calculated, BigDecimal score) {
        Objects.requireNonNull(calculated, "calculated");
        Objects.requireNonNull(score, "score");
        if (!status.isUnfinished()) {
            return false;
        }
        priority = calculated;
        priorityScore = score;
        return true;
    }

    /**
     * The class a maintenance manager chose instead of the calculated one (US-07.2), or the calculated class again
     * when the override is removed. The calculated score is kept. Only while the work is not finished: a finished
     * order's priority is history. The priority engine checks the reason and the safety minimum.
     *
     * @throws InvalidStateTransitionException when the order is completed, closed or cancelled
     */
    public void overridePriority(WorkOrderPriority chosen) {
        Objects.requireNonNull(chosen, "chosen");
        if (!status.isUnfinished()) {
            throw new InvalidStateTransitionException("work order " + formatNumber(number), status,
                    "override the priority of");
        }
        priority = chosen;
    }

    /** The lead technician or one of the current helpers. */
    public boolean isOnOrder(UUID userId) {
        return userId != null && (userId.equals(leadTechnicianId) || getHelperIds().contains(userId));
    }

    /** Is or ever was on the order, as lead or helper. */
    public boolean wasOnOrder(UUID userId) {
        return assignments.stream().anyMatch(assignment -> assignment.getTechnicianId().equals(userId));
    }

    /** Time spent IN_PROGRESS so far, holds excluded; the current stretch counts up to {@code now}. */
    public Duration workedTime(Instant now) {
        Duration worked = Duration.ofSeconds(workedSeconds);
        return inProgressSince == null || now.isBefore(inProgressSince)
                ? worked
                : worked.plus(Duration.between(inProgressSince, now));
    }

    private void stopClock(Instant at) {
        Objects.requireNonNull(at, "at");
        if (inProgressSince != null && !at.isBefore(inProgressSince)) {
            workedSeconds += Duration.between(inProgressSince, at).toSeconds();
        }
        inProgressSince = null;
    }

    private WorkOrderStatus requireStatus(String action, WorkOrderStatus... allowed) {
        for (WorkOrderStatus candidate : allowed) {
            if (status == candidate) {
                return status;
            }
        }
        throw new InvalidStateTransitionException("work order " + formatNumber(number), status, action);
    }

    private static String requireText(String value, String name) {
        String clean = Text.blankToNull(value);
        if (clean == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        return clean;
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
        estimatedMinutes = plan.estimatedMinutes();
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

    public Integer getEstimatedMinutes() {
        return estimatedMinutes;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getInProgressSince() {
        return inProgressSince;
    }

    public HoldReason getHoldReason() {
        return holdReason;
    }

    public String getHoldNote() {
        return holdNote;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public String getWorkNotes() {
        return workNotes;
    }

    public String getPartsUsed() {
        return partsUsed;
    }

    public UUID getVerifiedBy() {
        return verifiedBy;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancellationReason() {
        return cancellationReason;
    }

    public List<WorkOrderLabor> getLabor() {
        return Collections.unmodifiableList(labor);
    }

    public List<WorkOrderNote> getNotes() {
        return Collections.unmodifiableList(notes);
    }
}
