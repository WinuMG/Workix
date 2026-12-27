package com.workix.inventory.internal.service;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.inventory.InventoryErrorCode;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.StockMovement;
import com.workix.inventory.internal.domain.StockMovementRepository;
import com.workix.inventory.internal.domain.WorkOrderPart;
import com.workix.inventory.internal.domain.WorkOrderPartRepository;
import com.workix.inventory.internal.domain.WorkOrderPartRepository.LineKeys;
import com.workix.inventory.internal.service.LowStockAlerts.Level;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Parts reserved for, issued to and returned from work orders (US-09.2).
 * <p>
 * Locks are always taken in the same order, which also rules out deadlocks: first a share lock on the work order (its
 * status cannot change meanwhile, so an order cannot be cancelled while parts are being issued to it), then the
 * part's row lock (two people can never both take the last item), and only then is the line loaded.
 */
@Service
public class WorkOrderPartService {

    /** Parts are planned and reserved while the work is still to be done. */
    private static final Set<WorkOrderStatus> RESERVABLE = WorkOrderStatus.UNFINISHED;
    /** Parts are issued once someone is assigned to do the work. */
    private static final Set<WorkOrderStatus> ISSUABLE =
            EnumSet.of(WorkOrderStatus.ASSIGNED, WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.ON_HOLD);
    /** Leftovers are given back and reservations released until the order is closed or cancelled. */
    private static final Set<WorkOrderStatus> SETTLEABLE = EnumSet.of(WorkOrderStatus.OPEN, WorkOrderStatus.ASSIGNED,
            WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.ON_HOLD, WorkOrderStatus.COMPLETED);

    private final WorkOrderPartRepository lines;
    private final SparePartRepository parts;
    private final StockMovementRepository movements;
    private final WorkOrderDirectory workOrders;
    private final CurrentUserProvider currentUser;
    private final LowStockAlerts lowStock;

    WorkOrderPartService(WorkOrderPartRepository lines, SparePartRepository parts, StockMovementRepository movements,
            WorkOrderDirectory workOrders, CurrentUserProvider currentUser, LowStockAlerts lowStock) {
        this.lines = lines;
        this.parts = parts;
        this.movements = movements;
        this.workOrders = workOrders;
        this.currentUser = currentUser;
        this.lowStock = lowStock;
    }

    /** Filters for the list; {@code null} means "any". */
    public record LineFilter(UUID workOrderId, UUID partId) {
    }

    /**
     * A line with its part's current stock (US-09.2, 09.2.3) and its work order.
     *
     * @param workOrder {@code null} only if the order can no longer be found
     */
    public record LineView(WorkOrderPart line, SparePart part, WorkOrderSummary workOrder) {
    }

    @Transactional(readOnly = true)
    public Page<LineView> list(LineFilter filter, Pageable pageable) {
        Specification<WorkOrderPart> spec = Specification.unrestricted();
        if (filter.workOrderId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("workOrderId"), filter.workOrderId()));
        }
        if (filter.partId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("partId"), filter.partId()));
        }
        Page<WorkOrderPart> page = lines.findAll(spec, pageable);
        return page.map(views(page.getContent()));
    }

    @Transactional(readOnly = true)
    public LineView get(UUID id) {
        WorkOrderPart line = lines.findById(id).orElseThrow(() -> notFound(id));
        return views(List.of(line)).apply(line);
    }

    /**
     * Adds a part the job needs (or more of it) to an unfinished order; with {@code reserve} the quantity is held for
     * the order at once.
     */
    @Transactional
    public LineView add(UUID workOrderId, UUID partId, BigDecimal quantity, boolean reserve) {
        CurrentUser user = currentUser.require();
        WorkOrderSummary order = workOrders.lockShared(workOrderId).orElseThrow(() -> new BusinessRuleException(
                InventoryErrorCode.UNKNOWN_WORK_ORDER, "Work order " + workOrderId + " was not found."));
        requireExecutor(order, user);
        requireStatus(order, RESERVABLE, "add parts to");
        SparePart part = parts.findLockedById(partId).orElseThrow(() -> new BusinessRuleException(
                InventoryErrorCode.UNKNOWN_PART, "Spare part " + partId + " was not found."));
        if (!part.isActive()) {
            throw new BusinessRuleException(InventoryErrorCode.PART_INACTIVE,
                    "Part " + part.getPartNumber() + " is deactivated; it cannot be added to work orders.");
        }
        WorkOrderPart line = lines.findByWorkOrderIdAndPartId(workOrderId, partId)
                .orElseGet(() -> new WorkOrderPart(workOrderId, partId, user.userId()));
        line.require(quantity);
        Level before = LowStockAlerts.levelOf(part);
        if (reserve) {
            part.reserve(quantity);
            line.reserved(quantity);
        }
        lines.saveAndFlush(line);
        lowStock.check(part, before);
        return new LineView(line, part, order);
    }

    /** Holds more stock for the order; fails with 422 {@code STOCK_INSUFFICIENT} when not enough is available. */
    @Transactional
    public LineView reserve(UUID lineId, BigDecimal quantity) {
        Locked locked = lock(lineId, RESERVABLE, "reserve parts for");
        Level before = LowStockAlerts.levelOf(locked.part());
        locked.part().reserve(quantity);
        locked.line().reserved(quantity);
        LineView view = flushed(locked);
        lowStock.check(locked.part(), before);
        return view;
    }

    /** Gives held stock free again; {@code null} releases everything held for the line. */
    @Transactional
    public LineView release(UUID lineId, BigDecimal quantity) {
        Locked locked = lock(lineId, SETTLEABLE, "release parts of");
        BigDecimal amount = quantity != null ? quantity : locked.line().getQuantityReserved();
        if (amount.signum() == 0) {
            throw new BusinessRuleException(InventoryErrorCode.RELEASE_EXCEEDS_RESERVED,
                    "Nothing is reserved for this work order.");
        }
        locked.line().checkRelease(amount);
        Level before = LowStockAlerts.levelOf(locked.part());
        locked.part().release(amount);
        locked.line().released(amount);
        LineView view = flushed(locked);
        lowStock.check(locked.part(), before);
        return view;
    }

    /**
     * Takes stock out for the order (US-09.2): first what is reserved for it, then free stock. Recorded as a stock
     * movement at the average cost.
     */
    @Transactional
    public LineView issue(UUID lineId, BigDecimal quantity) {
        CurrentUser user = currentUser.require();
        Locked locked = lock(lineId, ISSUABLE, "issue parts to");
        SparePart part = locked.part();
        WorkOrderPart line = locked.line();
        BigDecimal fromReservation = line.fromReservation(quantity);
        Level before = LowStockAlerts.levelOf(part);
        BigDecimal cost = part.issue(quantity, fromReservation);
        line.issued(quantity, fromReservation, cost);
        movements.save(StockMovement.issue(part, line, quantity, part.getAverageUnitCost(), user.userId()));
        LineView view = flushed(locked);
        lowStock.check(part, before);
        return view;
    }

    /** Gives unused parts back into stock, at the cost they were issued at. */
    @Transactional
    public LineView giveBack(UUID lineId, BigDecimal quantity) {
        CurrentUser user = currentUser.require();
        Locked locked = lock(lineId, SETTLEABLE, "return parts from");
        SparePart part = locked.part();
        WorkOrderPart line = locked.line();
        BigDecimal unitCost = line.returnUnitCost(quantity);
        Level before = LowStockAlerts.levelOf(part);
        part.giveBack(quantity, unitCost);
        line.returned(quantity);
        movements.save(StockMovement.giveBack(part, line, quantity, unitCost, user.userId()));
        LineView view = flushed(locked);
        lowStock.check(part, before);
        return view;
    }

    /** Removes a part added by mistake, releasing what was held for it. A line with parts issued stays. */
    @Transactional
    public void remove(UUID lineId) {
        Locked locked = lock(lineId, RESERVABLE, "remove parts from");
        WorkOrderPart line = locked.line();
        if (line.getQuantityIssued().signum() > 0) {
            throw new BusinessRuleException(InventoryErrorCode.PART_ALREADY_ISSUED,
                    "Parts of this line were issued; return them instead of removing the line.");
        }
        Level before = LowStockAlerts.levelOf(locked.part());
        if (line.getQuantityReserved().signum() > 0) {
            locked.part().release(line.getQuantityReserved());
        }
        lines.delete(line);
        lines.flush();
        lowStock.check(locked.part(), before);
    }

    /**
     * The order was closed or cancelled: whatever is still reserved for it becomes available again (US-09.2).
     * Idempotent, so a redelivered event changes nothing.
     */
    @Transactional
    public void releaseAll(UUID workOrderId) {
        Map<UUID, SparePart> locked = new HashMap<>();
        for (UUID partId : lines.findReservedPartIds(workOrderId)) {
            parts.findLockedById(partId).ifPresent(part -> locked.put(partId, part));
        }
        for (WorkOrderPart line : lines.findByWorkOrderId(workOrderId)) {
            SparePart part = locked.get(line.getPartId());
            BigDecimal reserved = line.getQuantityReserved();
            if (part != null && reserved.signum() > 0) {
                Level before = LowStockAlerts.levelOf(part);
                part.release(reserved);
                line.released(reserved);
                lowStock.check(part, before);
            }
        }
        lines.flush();
    }

    private record Locked(WorkOrderPart line, SparePart part, WorkOrderSummary order) {
    }

    /** Writes the changes and returns the line as it is now. */
    private LineView flushed(Locked locked) {
        lines.flush();
        return new LineView(locked.line(), locked.part(), locked.order());
    }

    /** Takes the locks in the fixed order (order, part, line) and checks who may change the order's parts. */
    private Locked lock(UUID lineId, Set<WorkOrderStatus> allowed, String action) {
        CurrentUser user = currentUser.require();
        LineKeys keys = lines.findKeysById(lineId).orElseThrow(() -> notFound(lineId));
        WorkOrderSummary order = workOrders.lockShared(keys.getWorkOrderId()).orElseThrow(() -> notFound(lineId));
        requireExecutor(order, user);
        requireStatus(order, allowed, action);
        SparePart part = parts.findLockedById(keys.getPartId()).orElseThrow(() -> notFound(lineId));
        WorkOrderPart line = lines.findById(lineId).orElseThrow(() -> notFound(lineId));
        return new Locked(line, part, order);
    }

    /** Access matrix 5.2: technicians work on their own orders, meaning the ones they lead; managers on all. */
    private static void requireExecutor(WorkOrderSummary order, CurrentUser user) {
        if (!user.userId().equals(order.leadTechnicianId()) && !user.hasPermission(Permission.WORK_ORDER_MANAGE)) {
            throw new AccessDeniedException("Only the lead technician or a manager may change the parts of "
                    + order.numberLabel() + ".");
        }
    }

    private static void requireStatus(WorkOrderSummary order, Set<WorkOrderStatus> allowed, String action) {
        if (!allowed.contains(order.status())) {
            throw new BusinessRuleException(InventoryErrorCode.WORK_ORDER_NOT_OPEN_FOR_PARTS,
                    "You cannot " + action + " " + order.numberLabel() + " while it is "
                            + order.status().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ".");
        }
    }

    private Function<WorkOrderPart, LineView> views(Collection<WorkOrderPart> content) {
        Map<UUID, SparePart> partsById = parts.findAllById(
                content.stream().map(WorkOrderPart::getPartId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(SparePart::getId, Function.identity()));
        Map<UUID, WorkOrderSummary> orders = workOrders.findAll(
                content.stream().map(WorkOrderPart::getWorkOrderId).collect(Collectors.toSet()));
        return line -> new LineView(line, partsById.get(line.getPartId()), orders.get(line.getWorkOrderId()));
    }

    private static NotFoundException notFound(UUID id) {
        return NotFoundException.of("Work order part", id);
    }
}
