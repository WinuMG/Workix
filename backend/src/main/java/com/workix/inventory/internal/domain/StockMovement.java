package com.workix.inventory.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * One change of a part's quantity on hand (US-09.1), recorded with the balance and average cost after it. Never
 * changed afterwards: the movements of a part add up to its quantity on hand.
 */
@Entity
@Table(name = "stock_movement")
public class StockMovement extends OrganizationOwnedRecord {

    @Column(name = "part_id", nullable = false, updatable = false)
    private UUID partId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private StockMovementType type;

    @Column(name = "quantity", nullable = false, precision = 12, scale = 3, updatable = false)
    private BigDecimal quantity;

    @Column(name = "unit_cost", nullable = false, precision = 14, scale = 4, updatable = false)
    private BigDecimal unitCost;

    @Column(name = "quantity_after", nullable = false, precision = 12, scale = 3, updatable = false)
    private BigDecimal quantityAfter;

    @Column(name = "average_cost_after", nullable = false, precision = 14, scale = 4, updatable = false)
    private BigDecimal averageCostAfter;

    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_reason", length = 30, updatable = false)
    private AdjustmentReason adjustmentReason;

    @Column(name = "reference", length = 100, updatable = false)
    private String reference;

    @Column(name = "notes", length = 500, updatable = false)
    private String notes;

    @Column(name = "work_order_id", updatable = false)
    private UUID workOrderId;

    @Column(name = "work_order_part_id", updatable = false)
    private UUID workOrderPartId;

    /** The purchase request the goods were ordered with; only for receipts, and not for all of them. */
    @Column(name = "purchase_request_id", updatable = false)
    private UUID purchaseRequestId;

    @Column(name = "purchase_request_line_id", updatable = false)
    private UUID purchaseRequestLineId;

    @Column(name = "performed_by", updatable = false)
    private UUID performedBy;

    protected StockMovement() {
    }

    private StockMovement(SparePart part, StockMovementType type, BigDecimal quantity, BigDecimal unitCost,
            UUID performedBy) {
        this.partId = Objects.requireNonNull(part.getId(), "part must be saved");
        this.type = type;
        this.quantity = Quantities.quantity(quantity);
        this.unitCost = Quantities.unitCost(unitCost);
        this.quantityAfter = part.getQuantityOnHand();
        this.averageCostAfter = part.getAverageUnitCost();
        this.performedBy = performedBy;
    }

    /** Recorded after {@link SparePart#receive}. */
    public static StockMovement receipt(SparePart part, BigDecimal quantity, BigDecimal unitCost, String reference,
            String notes, UUID by) {
        StockMovement movement = new StockMovement(part, StockMovementType.RECEIPT, quantity, unitCost, by);
        movement.reference = reference;
        movement.notes = notes;
        return movement;
    }

    /** Recorded after {@link SparePart#receive} for goods that were ordered with a purchase request (US-09.4). */
    public static StockMovement orderedReceipt(SparePart part, PurchaseRequestLine line, BigDecimal quantity,
            BigDecimal unitCost, String reference, String notes, UUID by) {
        StockMovement movement = receipt(part, quantity, unitCost, reference, notes, by);
        movement.purchaseRequestId = line.getPurchaseRequest().getId();
        movement.purchaseRequestLineId = line.getId();
        return movement;
    }

    /** Recorded after {@link SparePart#adjust}; valued at the average cost. */
    public static StockMovement adjustment(SparePart part, BigDecimal change, AdjustmentReason reason,
            String reference, String notes, UUID by) {
        StockMovement movement = new StockMovement(part, StockMovementType.ADJUSTMENT, change,
                part.getAverageUnitCost(), by);
        movement.adjustmentReason = Objects.requireNonNull(reason, "reason");
        movement.reference = reference;
        movement.notes = notes;
        return movement;
    }

    /** Recorded after {@link SparePart#issue}; {@code quantity} is what was taken out (stored negative). */
    public static StockMovement issue(SparePart part, WorkOrderPart line, BigDecimal quantity, BigDecimal unitCost,
            UUID by) {
        StockMovement movement = new StockMovement(part, StockMovementType.ISSUE, quantity.negate(), unitCost, by);
        movement.workOrderId = line.getWorkOrderId();
        movement.workOrderPartId = line.getId();
        return movement;
    }

    /** Recorded after {@link SparePart#giveBack}. */
    public static StockMovement giveBack(SparePart part, WorkOrderPart line, BigDecimal quantity,
            BigDecimal unitCost, UUID by) {
        StockMovement movement = new StockMovement(part, StockMovementType.RETURN, quantity, unitCost, by);
        movement.workOrderId = line.getWorkOrderId();
        movement.workOrderPartId = line.getId();
        return movement;
    }

    public UUID getPartId() {
        return partId;
    }

    public StockMovementType getType() {
        return type;
    }

    /** Signed: in is positive, out negative. */
    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public BigDecimal getQuantityAfter() {
        return quantityAfter;
    }

    public BigDecimal getAverageCostAfter() {
        return averageCostAfter;
    }

    public AdjustmentReason getAdjustmentReason() {
        return adjustmentReason;
    }

    public String getReference() {
        return reference;
    }

    public String getNotes() {
        return notes;
    }

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public UUID getWorkOrderPartId() {
        return workOrderPartId;
    }

    public UUID getPurchaseRequestId() {
        return purchaseRequestId;
    }

    public UUID getPurchaseRequestLineId() {
        return purchaseRequestLineId;
    }

    public UUID getPerformedBy() {
        return performedBy;
    }
}
