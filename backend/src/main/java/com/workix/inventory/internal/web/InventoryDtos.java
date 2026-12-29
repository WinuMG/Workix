package com.workix.inventory.internal.web;

import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.internal.domain.AdjustmentReason;
import com.workix.inventory.internal.domain.PartDetails;
import com.workix.inventory.internal.domain.Quantities;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.StockMovement;
import com.workix.inventory.internal.domain.StockMovementType;
import com.workix.inventory.internal.domain.WorkOrderPart;
import com.workix.inventory.internal.service.SparePartService.Adjustment;
import com.workix.inventory.internal.service.SparePartService.MovementView;
import com.workix.inventory.internal.service.SparePartService.OpeningStock;
import com.workix.inventory.internal.service.SparePartService.PartView;
import com.workix.inventory.internal.service.SparePartService.Receipt;
import com.workix.inventory.internal.service.SparePartService.Summary;
import com.workix.inventory.internal.service.WorkOrderPartService.LineView;
import com.workix.inventory.internal.web.PurchasingDtos.PurchaseRequestReference;
import com.workix.inventory.internal.web.PurchasingDtos.SupplierReference;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Request and response bodies of the spare parts (US-09.1) and work order parts (US-09.2) APIs. */
final class InventoryDtos {

    private InventoryDtos() {
    }

    /**
     * A new spare part.
     *
     * @param partNumber      unique in the organization, stored in upper case
     * @param unit            for example EA, SET, L, KG, M
     * @param minimumStock    the reorder level; empty for none
     * @param maximumStock    how much to fill up to when ordering, at least the minimum; empty for none
     * @param preferredSupplierId where it is usually bought; must be active
     * @param critical        a critical spare: a recommendation is raised when it falls below its minimum
     * @param openingQuantity stock already in the store, recorded as the first receipt
     * @param openingUnitCost what the opening stock cost per unit
     */
    record CreatePartRequest(
            @NotBlank @Size(max = 50) String partNumber,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 1000) String description,
            @Size(max = 100) String category,
            @NotBlank @Size(max = 20) String unit,
            @Size(max = 100) String storageLocation,
            @DecimalMin("0.000") @Digits(integer = 9, fraction = 3) BigDecimal minimumStock,
            @Positive @Digits(integer = 9, fraction = 3) BigDecimal maximumStock,
            @Positive @Digits(integer = 9, fraction = 3) BigDecimal reorderQuantity,
            Boolean active,
            Boolean critical,
            UUID preferredSupplierId,
            @DecimalMin("0.000") @Digits(integer = 9, fraction = 3) BigDecimal openingQuantity,
            @DecimalMin("0.0000") @Digits(integer = 10, fraction = 4) BigDecimal openingUnitCost) {

        @Schema(hidden = true)
        @AssertTrue(message = "the maximum stock must not be below the minimum stock")
        boolean isMaximumStockValid() {
            return maximumStockValid(minimumStock, maximumStock);
        }

        PartDetails toDetails() {
            return new PartDetails(partNumber, name, description, category, unit, storageLocation, minimumStock,
                    maximumStock, reorderQuantity, active == null || active, Boolean.TRUE.equals(critical),
                    preferredSupplierId);
        }

        OpeningStock toOpening() {
            return new OpeningStock(openingQuantity, openingUnitCost);
        }
    }

    /**
     * A part's details as they should be; its stock changes through receipts, adjustments and work orders only.
     *
     * @param critical            a critical spare; empty means no
     * @param maximumStock        how much to fill up to when ordering, at least the minimum; empty for none
     * @param preferredSupplierId where it is usually bought; a newly chosen one must be active
     */
    record UpdatePartRequest(
            @NotBlank @Size(max = 50) String partNumber,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 1000) String description,
            @Size(max = 100) String category,
            @NotBlank @Size(max = 20) String unit,
            @Size(max = 100) String storageLocation,
            @DecimalMin("0.000") @Digits(integer = 9, fraction = 3) BigDecimal minimumStock,
            @Positive @Digits(integer = 9, fraction = 3) BigDecimal maximumStock,
            @Positive @Digits(integer = 9, fraction = 3) BigDecimal reorderQuantity,
            @NotNull Boolean active,
            Boolean critical,
            UUID preferredSupplierId,
            @NotNull Long version) {

        @Schema(hidden = true)
        @AssertTrue(message = "the maximum stock must not be below the minimum stock")
        boolean isMaximumStockValid() {
            return maximumStockValid(minimumStock, maximumStock);
        }

        PartDetails toDetails() {
            return new PartDetails(partNumber, name, description, category, unit, storageLocation, minimumStock,
                    maximumStock, reorderQuantity, active, Boolean.TRUE.equals(critical), preferredSupplierId);
        }
    }

    private static boolean maximumStockValid(BigDecimal minimum, BigDecimal maximum) {
        return minimum == null || maximum == null || maximum.compareTo(minimum) >= 0;
    }

    /**
     * Stock delivered into the store.
     *
     * @param reference a delivery note or purchase order number
     */
    record ReceiptRequest(
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @NotNull @DecimalMin("0.0000") @Digits(integer = 10, fraction = 4) BigDecimal unitCost,
            @Size(max = 100) String reference,
            @Size(max = 500) String notes) {

        Receipt toReceipt() {
            return new Receipt(quantity, unitCost, reference, notes);
        }
    }

    /**
     * A correction of the quantity on hand.
     *
     * @param change positive adds, negative removes; not zero
     * @param notes  required for the reason OTHER
     */
    record AdjustmentRequest(
            @NotNull @Digits(integer = 9, fraction = 3) BigDecimal change,
            @NotNull AdjustmentReason reason,
            @Size(max = 100) String reference,
            @Size(max = 500) String notes) {

        @Schema(hidden = true)
        @AssertTrue(message = "must not be zero")
        boolean isChangeNotZero() {
            return change == null || change.signum() != 0;
        }

        Adjustment toAdjustment() {
            return new Adjustment(change, reason, reference, notes);
        }
    }

    /**
     * One spare part with its stock.
     *
     * @param quantityAvailable on hand and not reserved for work orders
     * @param stockValue        on hand at the average cost
     * @param lowStock          active and available at or below the minimum stock
     * @param quantityOnOrder   ordered with purchase requests and not here yet
     * @param suggestedOrder    how much to order to fill the store up again, counting what is on order
     */
    record PartResponse(UUID id, String partNumber, String name, String description, String category, String unit,
            String storageLocation, BigDecimal minimumStock, BigDecimal maximumStock, BigDecimal reorderQuantity,
            boolean active,
            boolean critical, BigDecimal quantityOnHand, BigDecimal quantityReserved, BigDecimal quantityAvailable,
            BigDecimal averageUnitCost, BigDecimal stockValue, boolean lowStock, BigDecimal quantityOnOrder,
            BigDecimal suggestedOrder, SupplierReference preferredSupplier, Instant createdAt, Instant updatedAt,
            long version) {

        static PartResponse of(PartView view) {
            SparePart part = view.part();
            return new PartResponse(part.getId(), part.getPartNumber(), part.getName(), part.getDescription(),
                    part.getCategory(), part.getUnit(), part.getStorageLocation(), part.getMinimumStock(),
                    part.getMaximumStock(), part.getReorderQuantity(), part.isActive(), part.isCritical(), part.getQuantityOnHand(),
                    part.getQuantityReserved(), part.available(), part.getAverageUnitCost(), part.stockValue(),
                    part.isLowStock(), view.onOrder(), view.suggestedOrder(),
                    SupplierReference.of(view.preferredSupplier()),
                    part.getCreatedAt(), part.getUpdatedAt(), part.getVersion());
        }
    }

    /** @param lowStock active parts at or below their minimum stock, out of stock included */
    record PartSummaryResponse(long activeParts, long lowStock, long outOfStock, BigDecimal stockValue) {

        static PartSummaryResponse of(Summary summary) {
            return new PartSummaryResponse(summary.activeParts(), summary.lowStock(), summary.outOfStock(),
                    summary.stockValue());
        }
    }

    record PersonReference(UUID id, String fullName, boolean active) {

        static PersonReference of(UUID id, UserSummary person) {
            if (id == null) {
                return null;
            }
            return person == null ? new PersonReference(id, null, false)
                    : new PersonReference(id, person.fullName(), person.active());
        }
    }

    /** @param numberLabel for example {@code WO-000042} */
    record WorkOrderReference(UUID id, String numberLabel, WorkOrderStatus status) {

        static WorkOrderReference of(UUID id, WorkOrderSummary order) {
            if (id == null) {
                return null;
            }
            return order == null ? new WorkOrderReference(id, null, null)
                    : new WorkOrderReference(order.id(), order.numberLabel(), order.status());
        }
    }

    /**
     * One stock movement.
     *
     * @param quantity    signed: in is positive, out negative
     * @param value       {@code quantity * unitCost}
     * @param workOrder   the order an issue or return was for
     * @param purchaseRequest the request a receipt was ordered with
     * @param performedBy empty when the system recorded it
     */
    record MovementResponse(UUID id, StockMovementType type, BigDecimal quantity, BigDecimal unitCost,
            BigDecimal value, BigDecimal quantityAfter, BigDecimal averageCostAfter,
            AdjustmentReason adjustmentReason, String reference, String notes, WorkOrderReference workOrder,
            PurchaseRequestReference purchaseRequest, PersonReference performedBy, Instant createdAt) {

        static MovementResponse of(MovementView view) {
            StockMovement movement = view.movement();
            return new MovementResponse(movement.getId(), movement.getType(), movement.getQuantity(),
                    movement.getUnitCost(), Quantities.money(movement.getQuantity().multiply(movement.getUnitCost())),
                    movement.getQuantityAfter(), movement.getAverageCostAfter(), movement.getAdjustmentReason(),
                    movement.getReference(), movement.getNotes(),
                    WorkOrderReference.of(movement.getWorkOrderId(), view.workOrder()),
                    PurchaseRequestReference.of(view.purchaseRequest()),
                    PersonReference.of(movement.getPerformedBy(), view.performedBy()), movement.getCreatedAt());
        }
    }

    /**
     * Adds a part to a work order (US-09.2).
     *
     * @param quantity what the job needs (more of it, when the part is already on the order)
     * @param reserve  hold the quantity for the order now (default); fails when not enough is available
     */
    record AddWorkOrderPartRequest(
            @NotNull UUID workOrderId,
            @NotNull UUID partId,
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            Boolean reserve) {
    }

    record QuantityRequest(@NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity) {
    }

    /** @param quantity empty releases everything reserved for the line */
    record ReleaseRequest(@Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity) {
    }

    /**
     * The part's current stock, shown while parts are added to a work order (09.2.3).
     *
     * @param quantityAvailable on hand and not reserved for any work order
     */
    record PartStock(UUID id, String partNumber, String name, String unit, boolean active, BigDecimal quantityOnHand,
            BigDecimal quantityReserved, BigDecimal quantityAvailable, BigDecimal averageUnitCost) {

        static PartStock of(SparePart part) {
            return part == null ? null : new PartStock(part.getId(), part.getPartNumber(), part.getName(),
                    part.getUnit(), part.isActive(), part.getQuantityOnHand(), part.getQuantityReserved(),
                    part.available(), part.getAverageUnitCost());
        }
    }

    /**
     * One part on a work order.
     *
     * @param quantityInUse issued and not given back
     * @param shortfall     what the job still needs that is neither reserved nor issued
     * @param issuedCost    what the parts in use cost
     */
    record WorkOrderPartResponse(UUID id, WorkOrderReference workOrder, PartStock part, BigDecimal quantityRequired,
            BigDecimal quantityReserved, BigDecimal quantityIssued, BigDecimal quantityReturned,
            BigDecimal quantityInUse, BigDecimal shortfall, BigDecimal issuedCost, Instant createdAt,
            Instant updatedAt, long version) {

        static WorkOrderPartResponse of(LineView view) {
            WorkOrderPart line = view.line();
            return new WorkOrderPartResponse(line.getId(),
                    WorkOrderReference.of(line.getWorkOrderId(), view.workOrder()), PartStock.of(view.part()),
                    line.getQuantityRequired(), line.getQuantityReserved(), line.getQuantityIssued(),
                    line.getQuantityReturned(), line.inUse(), line.shortfall(), line.getIssuedCost(),
                    line.getCreatedAt(), line.getUpdatedAt(), line.getVersion());
        }
    }
}
