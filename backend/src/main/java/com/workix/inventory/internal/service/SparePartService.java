package com.workix.inventory.internal.service;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.InventoryErrorCode;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.internal.domain.AdjustmentReason;
import com.workix.inventory.internal.domain.PartDetails;
import com.workix.inventory.internal.domain.PurchaseRequest;
import com.workix.inventory.internal.domain.PurchaseRequestRepository;
import com.workix.inventory.internal.domain.PurchaseRequestRepository.PartQuantity;
import com.workix.inventory.internal.domain.Quantities;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.SparePartRepository.StockSummary;
import com.workix.inventory.internal.domain.StockMovement;
import com.workix.inventory.internal.domain.StockMovementRepository;
import com.workix.inventory.internal.domain.Supplier;
import com.workix.inventory.internal.domain.SupplierRepository;
import com.workix.inventory.internal.service.LowStockAlerts.Level;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.NotFoundException;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.workix.inventory.internal.domain.Text.blankToNull;

/**
 * Spare parts and their stock (US-09.1): register parts, receive stock (which updates the moving average cost),
 * adjust it after counts and losses, and find the parts that are low on stock. Every stock change is a
 * {@link StockMovement}, written with the part's row locked.
 */
@Service
public class SparePartService {

    static final String PART_NUMBER_CONSTRAINT = "uk_spare_part_organization_part_number";

    private final SparePartRepository parts;
    private final StockMovementRepository movements;
    private final WorkOrderDirectory workOrders;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final LowStockAlerts lowStock;
    private final StockReceipts receipts;
    private final SupplierRepository suppliers;
    private final PurchaseRequestRepository requests;

    SparePartService(SparePartRepository parts, StockMovementRepository movements, WorkOrderDirectory workOrders,
            UserDirectory users, CurrentUserProvider currentUser, LowStockAlerts lowStock, StockReceipts receipts,
            SupplierRepository suppliers, PurchaseRequestRepository requests) {
        this.parts = parts;
        this.movements = movements;
        this.workOrders = workOrders;
        this.users = users;
        this.currentUser = currentUser;
        this.lowStock = lowStock;
        this.receipts = receipts;
        this.suppliers = suppliers;
        this.requests = requests;
    }

    /**
     * Filters for the parts list; {@code null} means "any".
     *
     * @param query    part of the part number, name, description, category or storage location
     * @param lowStock only active parts whose available stock is at or below the reorder level
     */
    public record PartFilter(String query, String category, Boolean active, boolean lowStock) {
    }

    /**
     * A part with what surrounds it.
     *
     * @param onOrder           ordered with purchase requests and not here yet
     * @param preferredSupplier empty when there is none
     */
    public record PartView(SparePart part, BigDecimal onOrder, Supplier preferredSupplier) {

        /** How much to order now (FR-08). */
        public BigDecimal suggestedOrder() {
            return part.suggestedOrder(onOrder);
        }
    }

    /** Stock already in the store when a part is registered. */
    public record OpeningStock(BigDecimal quantity, BigDecimal unitCost) {
    }

    /** @param reference a delivery note or purchase order number */
    public record Receipt(BigDecimal quantity, BigDecimal unitCost, String reference, String notes) {
    }

    /**
     * @param change positive adds, negative removes
     * @param notes  required for {@link AdjustmentReason#OTHER}
     */
    public record Adjustment(BigDecimal change, AdjustmentReason reason, String reference, String notes) {
    }

    /**
     * @param workOrder       the order an issue or return was for; empty for receipts and adjustments
     * @param purchaseRequest the request a receipt was ordered with; empty for any other movement
     */
    public record MovementView(StockMovement movement, WorkOrderSummary workOrder, PurchaseRequest purchaseRequest,
            UserSummary performedBy) {
    }

    /** @param lowStock active parts at or below their reorder level, out of stock included */
    public record Summary(long activeParts, long lowStock, long outOfStock, BigDecimal stockValue) {
    }

    @Transactional(readOnly = true)
    public Page<PartView> list(PartFilter filter, Pageable pageable) {
        Page<SparePart> page = parts.findAll(matching(filter), pageable);
        return page.map(views(page.getContent()));
    }

    @Transactional(readOnly = true)
    public PartView get(UUID id) {
        return view(parts.findById(id).orElseThrow(() -> notFound(id)));
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        StockSummary summary = parts.summarize();
        return new Summary(summary.getActiveParts(), summary.getLowStock(), summary.getOutOfStock(),
                Quantities.money(summary.getStockValue()));
    }

    /** Registers a part; stock already in the store is recorded as its first receipt. */
    @Transactional
    public PartView create(PartDetails details, OpeningStock opening) {
        CurrentUser user = currentUser.require();
        requireSupplier(details.supplierId(), null);
        requirePartNumberFree(details.partNumber(), null);
        SparePart part = save(new SparePart(details));
        Level before = Level.FINE;
        if (opening != null && opening.quantity() != null && opening.quantity().signum() > 0) {
            part.receive(opening.quantity(), Objects.requireNonNullElse(opening.unitCost(), BigDecimal.ZERO));
            movements.save(StockMovement.receipt(part, opening.quantity(), part.getAverageUnitCost(),
                    null, "Opening balance", user.userId()));
            parts.flush();
        }
        // Registering a critical spare the store does not have yet is a shortage; ordinary parts are not announced.
        lowStock.checkCritical(part, before);
        return view(part);
    }

    /** @throws com.workix.shared.error.StaleVersionException when {@code version} is not the current one */
    @Transactional
    public PartView update(UUID id, long version, PartDetails details) {
        SparePart part = lock(id);
        part.checkVersion(version);
        requirePartNumberFree(details.partNumber(), id);
        requireSupplier(details.supplierId(), part.getPreferredSupplierId());
        Level before = LowStockAlerts.levelOf(part);
        part.change(details);
        save(part);
        lowStock.check(part, before);
        return view(part);
    }

    /** Stock delivered (US-09.1); the average cost takes the receipt's unit cost into account. */
    @Transactional
    public PartView receive(UUID id, Receipt receipt) {
        CurrentUser user = currentUser.require();
        SparePart part = lock(id);
        receipts.book(part, receipt.quantity(), receipt.unitCost(),
                received -> StockMovement.receipt(received, receipt.quantity(), receipt.unitCost(),
                        blankToNull(receipt.reference()), blankToNull(receipt.notes()), user.userId()));
        return view(part);
    }

    /** Corrects the quantity on hand (US-09.1); reserved stock cannot be adjusted away. */
    @Transactional
    public PartView adjust(UUID id, Adjustment adjustment) {
        CurrentUser user = currentUser.require();
        String notes = blankToNull(adjustment.notes());
        if (adjustment.reason() == AdjustmentReason.OTHER && notes == null) {
            throw new BusinessRuleException(InventoryErrorCode.ADJUSTMENT_NOTE_REQUIRED,
                    "Say what happened when the reason is Other.");
        }
        SparePart part = lock(id);
        Level before = LowStockAlerts.levelOf(part);
        part.adjust(adjustment.change());
        movements.save(StockMovement.adjustment(part, adjustment.change(), adjustment.reason(),
                blankToNull(adjustment.reference()), notes, user.userId()));
        parts.flush();
        lowStock.check(part, before);
        return view(part);
    }

    /** The part's stock movements, with the work orders and people they name. */
    @Transactional(readOnly = true)
    public Page<MovementView> movements(UUID partId, Pageable pageable) {
        if (!parts.existsById(partId)) {
            throw notFound(partId);
        }
        Page<StockMovement> page = movements.findByPartId(partId, pageable);
        List<StockMovement> content = page.getContent();
        Map<UUID, WorkOrderSummary> orders = workOrders.findAll(
                content.stream().map(StockMovement::getWorkOrderId).filter(Objects::nonNull).toList());
        Map<UUID, UserSummary> people = users.findUsers(
                content.stream().map(StockMovement::getPerformedBy).filter(Objects::nonNull).toList());
        Map<UUID, PurchaseRequest> ordered = requests.findAllById(
                        content.stream().map(StockMovement::getPurchaseRequestId).filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(PurchaseRequest::getId, Function.identity()));
        // Movements the system recorded, such as the demo stock, name nobody; an empty Map.of() rejects a null key.
        return page.map(movement -> new MovementView(movement,
                movement.getWorkOrderId() == null ? null : orders.get(movement.getWorkOrderId()),
                movement.getPurchaseRequestId() == null ? null : ordered.get(movement.getPurchaseRequestId()),
                movement.getPerformedBy() == null ? null : people.get(movement.getPerformedBy())));
    }

    private PartView view(SparePart part) {
        return views(List.of(part)).apply(part);
    }

    private Function<SparePart, PartView> views(List<SparePart> found) {
        if (found.isEmpty()) {
            return part -> new PartView(part, Quantities.ZERO, null);
        }
        Map<UUID, BigDecimal> onOrder = requests.sumOutstanding(found.stream().map(SparePart::getId).toList(),
                        PurchaseRequestStatus.ON_ORDER).stream()
                .collect(Collectors.toMap(PartQuantity::getPartId, PartQuantity::getQuantity));
        Map<UUID, Supplier> preferred = suppliers.findAllById(found.stream().map(SparePart::getPreferredSupplierId)
                        .filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Supplier::getId, Function.identity()));
        return part -> new PartView(part, onOrder.getOrDefault(part.getId(), Quantities.ZERO),
                part.getPreferredSupplierId() == null ? null : preferred.get(part.getPreferredSupplierId()));
    }

    /** A new preferred supplier must be active; one that was deactivated later may stay. */
    private void requireSupplier(UUID supplierId, UUID current) {
        if (supplierId != null && !supplierId.equals(current)) {
            Suppliers.requireActive(suppliers, supplierId);
        }
    }

    private SparePart lock(UUID id) {
        return parts.findLockedById(id).orElseThrow(() -> notFound(id));
    }

    private SparePart save(SparePart part) {
        try {
            return parts.saveAndFlush(part);
        } catch (DataIntegrityViolationException e) {
            if (Constraints.violates(e, PART_NUMBER_CONSTRAINT)) {
                throw partNumberTaken(part.getPartNumber());
            }
            throw e;
        }
    }

    private void requirePartNumberFree(String partNumber, UUID exceptId) {
        boolean taken = exceptId == null
                ? parts.existsByPartNumber(partNumber)
                : parts.existsByPartNumberAndIdNot(partNumber, exceptId);
        if (taken) {
            throw partNumberTaken(partNumber);
        }
    }

    private static ConflictException partNumberTaken(String partNumber) {
        return new ConflictException(InventoryErrorCode.PART_NUMBER_TAKEN,
                "A part with part number '" + partNumber + "' already exists.");
    }

    private static NotFoundException notFound(UUID id) {
        return NotFoundException.of("Spare part", id);
    }

    private static Specification<SparePart> matching(PartFilter filter) {
        Specification<SparePart> spec = Specification.unrestricted();
        String query = blankToNull(filter.query());
        if (query != null) {
            String pattern = "%" + Like.escape(query.toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, q, cb) -> cb.or(
                    cb.like(cb.lower(root.get("partNumber")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("name")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("description")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("category")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("storageLocation")), pattern, Like.ESCAPE)));
        }
        String category = blankToNull(filter.category());
        if (category != null) {
            spec = spec.and((root, q, cb) -> cb.equal(cb.lower(root.get("category")),
                    category.toLowerCase(Locale.ROOT)));
        }
        if (filter.active() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("active"), filter.active()));
        }
        if (filter.lowStock()) {
            spec = spec.and((root, q, cb) -> cb.and(cb.isTrue(root.get("active")), cb.le(
                    cb.diff(root.get("quantityOnHand"), root.<BigDecimal>get("quantityReserved")),
                    root.get("minimumStock"))));
        }
        return spec;
    }
}
