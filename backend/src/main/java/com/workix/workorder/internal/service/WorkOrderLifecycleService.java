package com.workix.workorder.internal.service;

import com.workix.equipment.EquipmentMaintenance;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.BusinessRuleException;
import com.workix.workorder.HoldReason;
import com.workix.workorder.IssuedParts;
import com.workix.workorder.IssuedParts.OutstandingPart;
import com.workix.workorder.MaintenanceCompleted;
import com.workix.workorder.WorkOrderErrorCode;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderStatusChanged;
import com.workix.workorder.internal.domain.TaskResult;
import com.workix.workorder.internal.domain.Text;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderLabor;
import com.workix.workorder.internal.service.WorkOrderService.WorkOrderView;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Executing (US-05.2), verifying, rejecting and cancelling (US-05.3) work orders, following the lifecycle of FR-04.
 * <p>
 * Who may do what: the lead technician executes the work (start, hold, resume, checklist, complete); a user who
 * manages work orders may do it in their place. Anyone on the order records their own labor hours and writes progress
 * notes; the lead or a manager may record hours for anyone who is or was on the order. Verifying and rejecting need
 * {@code WORK_ORDER_CLOSE} and cancelling {@code WORK_ORDER_MANAGE} (checked on the endpoints).
 */
@Service
public class WorkOrderLifecycleService {

    private final WorkOrderAccess access;
    private final CurrentUserProvider currentUser;
    private final EquipmentMaintenance equipment;
    private final OrganizationSettingsLookup settings;
    private final ObjectProvider<IssuedParts> issuedParts;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    WorkOrderLifecycleService(WorkOrderAccess access, CurrentUserProvider currentUser, EquipmentMaintenance equipment,
            OrganizationSettingsLookup settings, ObjectProvider<IssuedParts> issuedParts,
            ApplicationEventPublisher events, Clock clock) {
        this.access = access;
        this.currentUser = currentUser;
        this.equipment = equipment;
        this.settings = settings;
        this.issuedParts = issuedParts;
        this.events = events;
        this.clock = clock;
    }

    // --- Execution (US-05.2) ------------------------------------------------------------------------------------

    /** ASSIGNED to IN_PROGRESS; stopped equipment becomes Under Maintenance (FR-04). */
    @Transactional
    public WorkOrderView start(UUID id, long version) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadForChange(id, version);
        requireLeadOrManager(order, user, "start");
        WorkOrderStatus previous = order.getStatus();
        order.start(user.userId(), clock.instant());
        equipment.startMaintenance(order.getEquipmentId(),
                "Work order " + WorkOrder.formatNumber(order.getNumber()) + " started");
        return changed(order, previous, user, null);
    }

    @Transactional
    public WorkOrderView hold(UUID id, long version, HoldReason reason, String note) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadForChange(id, version);
        requireLeadOrManager(order, user, "put on hold");
        WorkOrderStatus previous = order.getStatus();
        order.hold(reason, note, user.userId(), clock.instant());
        return changed(order, previous, user, order.getHistory().getLast().getReason());
    }

    @Transactional
    public WorkOrderView resume(UUID id, long version) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadForChange(id, version);
        requireLeadOrManager(order, user, "resume");
        WorkOrderStatus previous = order.getStatus();
        order.resume(user.userId(), clock.instant());
        return changed(order, previous, user, null);
    }

    /** Records the result of one checklist task (US-05.2: checklist results are required to complete). */
    @Transactional
    public WorkOrderView recordTaskResult(UUID id, long version, UUID taskId, TaskResult result, String note) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadForChange(id, version);
        requireLeadOrManager(order, user, "check off tasks of");
        order.recordTaskResult(taskId, result, note, user.userId(), clock.instant());
        access.flush();
        return access.detail(order);
    }

    /** IN_PROGRESS to COMPLETED; needs work notes, parts used, labor hours and every checklist result. */
    @Transactional
    public WorkOrderView complete(UUID id, long version, String workNotes, String partsUsed) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadForChange(id, version);
        requireLeadOrManager(order, user, "complete");
        WorkOrderStatus previous = order.getStatus();
        order.complete(workNotes, partsUsed, user.userId(), clock.instant());
        return changed(order, previous, user, null);
    }

    /**
     * Records labor hours (FR-04: labor hours per technician).
     *
     * @param technicianId whose hours; {@code null} for the caller's own
     */
    @Transactional
    public WorkOrderView addLabor(UUID id, UUID technicianId, LocalDate workDate, BigDecimal hours, String notes) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadLocked(id);
        UUID technician = technicianId == null ? user.userId() : technicianId;
        boolean forThemselves = technician.equals(user.userId()) && order.isOnOrder(user.userId());
        if (!forThemselves && !isLeadOrManager(order, user)) {
            throw new AccessDeniedException("Only people on the work order record their own hours; the lead "
                    + "technician or a manager records hours for others.");
        }
        order.addLabor(technician, workDate, hours, notes, user.userId(), today());
        access.flush();
        return access.detail(order);
    }

    /** Removes a labor entry entered by mistake: by whoever recorded it, the lead technician or a manager. */
    @Transactional
    public WorkOrderView removeLabor(UUID id, UUID laborId) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadLocked(id);
        WorkOrderLabor entry = order.findLabor(laborId);
        if (!entry.getRecordedBy().equals(user.userId()) && !isLeadOrManager(order, user)) {
            throw new AccessDeniedException("Only whoever recorded the hours, the lead or a manager removes them.");
        }
        order.removeLabor(laborId);
        access.flush();
        return access.detail(order);
    }

    /** A progress note by someone on the order or a manager. */
    @Transactional
    public WorkOrderView addNote(UUID id, String text) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadLocked(id);
        if (!order.isOnOrder(user.userId()) && !user.hasPermission(Permission.WORK_ORDER_MANAGE)) {
            throw new AccessDeniedException("Only people on the work order or a manager write progress notes.");
        }
        order.addNote(user.userId(), text);
        access.flush();
        return access.detail(order);
    }

    // --- Verification and cancellation (US-05.3) ----------------------------------------------------------------

    /** COMPLETED to CLOSED; announces {@link MaintenanceCompleted}. */
    @Transactional
    public WorkOrderView verify(UUID id, long version) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadForChange(id, version);
        WorkOrderStatus previous = order.getStatus();
        order.verify(user.userId(), clock.instant());
        WorkOrderView view = changed(order, previous, user, null);
        events.publishEvent(new MaintenanceCompleted(UUID.randomUUID(), order.getOrganizationId(), order.getId(),
                order.getNumber(), order.getType(), order.getSource(), order.getEquipmentId(), order.getScheduleId(),
                order.getFailureReportId(), order.getCompletedAt(), order.getClosedAt(), order.getVerifiedBy()));
        return view;
    }

    /** COMPLETED back to IN_PROGRESS for rework; the reason is kept in the status history. */
    @Transactional
    public WorkOrderView reject(UUID id, long version, String reason) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadForChange(id, version);
        WorkOrderStatus previous = order.getStatus();
        order.reject(reason, user.userId(), clock.instant());
        return changed(order, previous, user, Text.blankToNull(reason));
    }

    /**
     * OPEN, ASSIGNED or ON_HOLD to CANCELLED. Parts already issued to the order must first be returned or recorded
     * as consumed (US-05.3); inventory releases the remaining reservations when it sees the cancellation.
     *
     * @throws BusinessRuleException {@code PARTS_NOT_SETTLED} listing the parts that are still out
     */
    @Transactional
    public WorkOrderView cancel(UUID id, long version, String reason) {
        CurrentUser user = currentUser.require();
        WorkOrder order = access.loadForChange(id, version);
        order.checkCancellable();
        List<OutstandingPart> outstanding = issuedParts.orderedStream()
                .flatMap(parts -> parts.outstanding(order.getId()).stream())
                .toList();
        if (!outstanding.isEmpty()) {
            throw new BusinessRuleException(WorkOrderErrorCode.PARTS_NOT_SETTLED,
                    "Return these parts or record them as consumed before cancelling: " + outstanding.stream()
                            .map(part -> part.quantity().stripTrailingZeros().toPlainString() + " " + part.unit()
                                    + " " + part.partNumber() + " " + part.description())
                            .collect(Collectors.joining(", ")) + ".");
        }
        WorkOrderStatus previous = order.getStatus();
        order.cancel(reason, user.userId(), clock.instant());
        return changed(order, previous, user, Text.blankToNull(reason));
    }

    private WorkOrderView changed(WorkOrder order, WorkOrderStatus previous, CurrentUser user, String reason) {
        access.flush();
        events.publishEvent(new WorkOrderStatusChanged(UUID.randomUUID(), order.getOrganizationId(), order.getId(),
                previous, order.getStatus(), user.userId(), reason, clock.instant()));
        return access.detail(order);
    }

    private static boolean isLeadOrManager(WorkOrder order, CurrentUser user) {
        return user.userId().equals(order.getLeadTechnicianId())
                || user.hasPermission(Permission.WORK_ORDER_MANAGE);
    }

    /** Access matrix 5.2: technicians execute their own work orders only; here "own" means they lead it. */
    private static void requireLeadOrManager(WorkOrder order, CurrentUser user, String action) {
        if (!isLeadOrManager(order, user)) {
            throw new AccessDeniedException("Only the lead technician or a manager may " + action + " "
                    + WorkOrder.formatNumber(order.getNumber()) + ".");
        }
    }

    private LocalDate today() {
        return LocalDate.ofInstant(Instant.now(clock), settings.timeZone());
    }
}
