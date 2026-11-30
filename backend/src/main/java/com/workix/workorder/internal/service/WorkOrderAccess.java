package com.workix.workorder.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.identity.UserDirectory;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.error.StaleVersionException;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderAssignment;
import com.workix.workorder.internal.domain.WorkOrderLabor;
import com.workix.workorder.internal.domain.WorkOrderNote;
import com.workix.workorder.internal.domain.WorkOrderRepository;
import com.workix.workorder.internal.domain.WorkOrderStatusHistory;
import com.workix.workorder.internal.domain.WorkOrderTask;
import com.workix.workorder.internal.service.WorkOrderService.WorkOrderView;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Loading work orders for reading and for changing them, shared by the services of this module.
 * <p>
 * A loaded order is managed: changes are written by {@code flush()}. {@code save()} would merge it, and a merge copies
 * new assignments, history entries and notes (collections that only cascade persist) as empty rows.
 */
@Component
class WorkOrderAccess {

    private final WorkOrderRepository workOrders;
    private final EquipmentCatalog equipment;
    private final UserDirectory users;
    private final EntityManager entityManager;
    private final Clock clock;

    WorkOrderAccess(WorkOrderRepository workOrders, EquipmentCatalog equipment, UserDirectory users,
            EntityManager entityManager, Clock clock) {
        this.workOrders = workOrders;
        this.equipment = equipment;
        this.users = users;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    WorkOrder load(UUID id) {
        return workOrders.findById(id).orElseThrow(() -> notFound(id));
    }

    /**
     * Loads an order the caller wants to change and checks that the caller saw its current version. Every change
     * then takes a new version, also one that only touches the technicians or the checklist (rows of other tables),
     * and the row stays locked until the transaction ends: of two changes made at the same time, the second waits
     * for the first and then fails with 409 instead of overwriting it.
     */
    WorkOrder loadForChange(UUID id, long version) {
        WorkOrder order = load(id);
        order.checkVersion(version);
        try {
            entityManager.lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        } catch (OptimisticLockException e) {
            throw new StaleVersionException("WorkOrder", id);
        }
        return order;
    }

    /**
     * Loads and locks an order for a change that carries no version (labor, notes, calculated priority): such
     * changes wait for each other and for versioned changes, and then see their result.
     */
    WorkOrder loadLocked(UUID id) {
        return workOrders.findLockedById(id).orElseThrow(() -> notFound(id));
    }

    /** Writes pending changes of managed orders (never {@code save()} a loaded order, see the class comment). */
    void flush() {
        workOrders.flush();
    }

    /** Loads the checklist, technicians, labor, notes and history (inside the transaction) and everyone they name. */
    WorkOrderView detail(WorkOrder order) {
        Set<UUID> people = new LinkedHashSet<>();
        people.add(order.getCreatedBy());
        people.add(order.getLeadTechnicianId());
        people.add(order.getVerifiedBy());
        for (WorkOrderTask task : order.getTasks()) {
            people.add(task.getCompletedBy());
        }
        for (WorkOrderAssignment assignment : order.getAssignments()) {
            people.add(assignment.getTechnicianId());
            people.add(assignment.getAssignedBy());
            people.add(assignment.getReleasedBy());
        }
        for (WorkOrderLabor entry : order.getLabor()) {
            people.add(entry.getTechnicianId());
            people.add(entry.getRecordedBy());
        }
        for (WorkOrderNote note : order.getNotes()) {
            people.add(note.getAuthorId());
        }
        for (WorkOrderStatusHistory entry : order.getHistory()) {
            people.add(entry.getChangedBy());
            people.add(entry.getLeadTechnicianId());
            people.add(entry.getPreviousLeadTechnicianId());
            people.addAll(entry.getHelperIds());
        }
        people.remove(null);
        return new WorkOrderView(order, equipment.find(order.getEquipmentId()).orElse(null),
                users.findUsers(people), clock.instant());
    }

    private static NotFoundException notFound(UUID id) {
        return NotFoundException.of("Work order", id);
    }
}
