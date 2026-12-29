package com.workix.inventory.internal.domain;

import com.workix.inventory.InventoryErrorCode;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** One part on a purchase request: how much is wanted, what it should cost, and how much has arrived. */
@Entity
@Table(name = "purchase_request_line")
public class PurchaseRequestLine extends OrganizationOwnedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_request_id", nullable = false, updatable = false)
    private PurchaseRequest purchaseRequest;

    @Column(name = "part_id", nullable = false, updatable = false)
    private UUID partId;

    @Column(name = "position", nullable = false)
    private int position;

    @Column(name = "quantity", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantity;

    @Column(name = "estimated_unit_cost", nullable = false, precision = 14, scale = 4)
    private BigDecimal estimatedUnitCost;

    @Column(name = "quantity_received", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantityReceived = Quantities.ZERO;

    protected PurchaseRequestLine() {
    }

    PurchaseRequestLine(PurchaseRequest purchaseRequest, UUID partId) {
        this.purchaseRequest = Objects.requireNonNull(purchaseRequest, "purchaseRequest");
        this.partId = Objects.requireNonNull(partId, "partId");
    }

    void plan(int position, BigDecimal quantity, BigDecimal estimatedUnitCost) {
        this.position = position;
        this.quantity = Quantities.positive(quantity, "quantity");
        this.estimatedUnitCost = Quantities.unitCost(estimatedUnitCost);
    }

    /** More than was ordered is refused: the extra goods would have been bought without approval. */
    void receive(BigDecimal arrived) {
        BigDecimal amount = Quantities.positive(arrived, "quantity");
        if (amount.compareTo(outstanding()) > 0) {
            throw new BusinessRuleException(InventoryErrorCode.RECEIPT_EXCEEDS_ORDER,
                    "Only " + Quantities.format(outstanding()) + " more of this part was ordered; "
                            + Quantities.format(amount) + " cannot be received.");
        }
        quantityReceived = quantityReceived.add(amount);
    }

    /** Ordered and not here yet. */
    public BigDecimal outstanding() {
        return quantity.subtract(quantityReceived);
    }

    public BigDecimal estimatedCost() {
        return Quantities.money(quantity.multiply(estimatedUnitCost));
    }

    public PurchaseRequest getPurchaseRequest() {
        return purchaseRequest;
    }

    public UUID getPartId() {
        return partId;
    }

    public int getPosition() {
        return position;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getEstimatedUnitCost() {
        return estimatedUnitCost;
    }

    public BigDecimal getQuantityReceived() {
        return quantityReceived;
    }
}
