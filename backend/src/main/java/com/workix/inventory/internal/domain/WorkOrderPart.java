package com.workix.inventory.internal.domain;

import com.workix.inventory.InventoryErrorCode;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

/**
 * One part on a work order (US-09.2): how much the job needs, how much is held for it, how much was issued and how
 * much was given back. Changed only together with the part's stock, under the part's row lock.
 */
@Entity
@Table(name = "work_order_part")
public class WorkOrderPart extends OrganizationOwnedEntity {

    @Column(name = "work_order_id", nullable = false, updatable = false)
    private UUID workOrderId;

    @Column(name = "part_id", nullable = false, updatable = false)
    private UUID partId;

    @Column(name = "quantity_required", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantityRequired = Quantities.ZERO;

    @Column(name = "quantity_reserved", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantityReserved = Quantities.ZERO;

    @Column(name = "quantity_issued", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantityIssued = Quantities.ZERO;

    @Column(name = "quantity_returned", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantityReturned = Quantities.ZERO;

    @Column(name = "issued_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal issuedCost = Quantities.money(BigDecimal.ZERO);

    @Column(name = "added_by", updatable = false)
    private UUID addedBy;

    protected WorkOrderPart() {
    }

    public WorkOrderPart(UUID workOrderId, UUID partId, UUID addedBy) {
        this.workOrderId = Objects.requireNonNull(workOrderId, "workOrderId");
        this.partId = Objects.requireNonNull(partId, "partId");
        this.addedBy = addedBy;
    }

    /** Issued and neither given back nor (once the order is completed) counted as used. */
    public BigDecimal inUse() {
        return quantityIssued.subtract(quantityReturned);
    }

    /** What the job still needs that is neither held nor issued. */
    public BigDecimal shortfall() {
        BigDecimal missing = quantityRequired.subtract(quantityReserved).subtract(inUse());
        return missing.signum() > 0 ? missing : Quantities.ZERO;
    }

    /** The job needs {@code quantity} more. */
    public void require(BigDecimal quantity) {
        quantityRequired = quantityRequired.add(Quantities.positive(quantity, "quantity"));
    }

    /** Recorded after {@link SparePart#reserve}. */
    public void reserved(BigDecimal quantity) {
        quantityReserved = quantityReserved.add(Quantities.positive(quantity, "quantity"));
        coverRequired();
    }

    /** Checks a release before the part gives the stock free. */
    public void checkRelease(BigDecimal quantity) {
        if (Quantities.positive(quantity, "quantity").compareTo(quantityReserved) > 0) {
            throw new BusinessRuleException(InventoryErrorCode.RELEASE_EXCEEDS_RESERVED,
                    "Only " + Quantities.format(quantityReserved) + " is reserved for this work order.");
        }
    }

    /** Recorded after {@link SparePart#release}. */
    public void released(BigDecimal quantity) {
        checkRelease(quantity);
        quantityReserved = quantityReserved.subtract(Quantities.quantity(quantity));
    }

    /** How much of an issue of {@code quantity} comes out of this order's reservation; the rest must be free stock. */
    public BigDecimal fromReservation(BigDecimal quantity) {
        return quantityReserved.min(Quantities.positive(quantity, "quantity"));
    }

    /** Recorded after {@link SparePart#issue}. */
    public void issued(BigDecimal quantity, BigDecimal fromReservation, BigDecimal cost) {
        quantityReserved = quantityReserved.subtract(Quantities.quantity(fromReservation));
        quantityIssued = quantityIssued.add(Quantities.positive(quantity, "quantity"));
        issuedCost = issuedCost.add(Quantities.money(cost));
        coverRequired();
    }

    /**
     * The unit cost at which {@code quantity} goes back into stock: what this order paid on average for the parts it
     * still has, so returning everything brings its parts cost back to zero.
     */
    public BigDecimal returnUnitCost(BigDecimal quantity) {
        BigDecimal amount = Quantities.positive(quantity, "quantity");
        if (amount.compareTo(inUse()) > 0) {
            throw new BusinessRuleException(InventoryErrorCode.RETURN_EXCEEDS_ISSUED,
                    "Only " + Quantities.format(inUse()) + " is issued to this work order and not given back.");
        }
        return issuedCost.divide(inUse(), Quantities.UNIT_COST_SCALE, RoundingMode.HALF_UP);
    }

    /** Recorded after {@link SparePart#giveBack}. */
    public void returned(BigDecimal quantity) {
        BigDecimal amount = Quantities.positive(quantity, "quantity");
        returnUnitCost(amount);
        BigDecimal cost = amount.compareTo(inUse()) == 0
                ? issuedCost
                : Quantities.money(issuedCost.multiply(amount).divide(inUse(), 8, RoundingMode.HALF_UP));
        quantityReturned = quantityReturned.add(amount);
        issuedCost = issuedCost.subtract(cost).max(Quantities.money(BigDecimal.ZERO));
    }

    /** What is held or used is at least what the job needs. */
    private void coverRequired() {
        quantityRequired = quantityRequired.max(quantityReserved.add(inUse()));
    }

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public UUID getPartId() {
        return partId;
    }

    public BigDecimal getQuantityRequired() {
        return quantityRequired;
    }

    public BigDecimal getQuantityReserved() {
        return quantityReserved;
    }

    public BigDecimal getQuantityIssued() {
        return quantityIssued;
    }

    public BigDecimal getQuantityReturned() {
        return quantityReturned;
    }

    public BigDecimal getIssuedCost() {
        return issuedCost;
    }

    public UUID getAddedBy() {
        return addedBy;
    }
}
