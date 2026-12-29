package com.workix.inventory.internal.domain;

import com.workix.inventory.InventoryErrorCode;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.OptimisticLock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * A spare part and its stock (US-09.1): how much is on hand, how much of that is reserved for work orders, and the
 * moving average unit cost.
 * <p>
 * The stock fields change with every movement, so they do not take a new version
 * ({@code @OptimisticLock(excluded = true)}): a receipt does not make someone's open edit form stale. Every change to
 * a part, stock or details, is made on a row locked with {@link SparePartRepository#findLockedById}, so no change is
 * lost and two people can never both take the last item.
 */
@Entity
@Table(name = "spare_part")
public class SparePart extends OrganizationOwnedEntity {

    @Column(name = "part_number", nullable = false, length = 50)
    private String partNumber;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "category", length = 100)
    private String category;

    @Column(name = "unit", nullable = false, length = 20)
    private String unit;

    @Column(name = "storage_location", length = 100)
    private String storageLocation;

    @Column(name = "minimum_stock", nullable = false, precision = 12, scale = 3)
    private BigDecimal minimumStock;

    @Column(name = "maximum_stock", precision = 12, scale = 3)
    private BigDecimal maximumStock;

    @Column(name = "reorder_quantity", precision = 12, scale = 3)
    private BigDecimal reorderQuantity;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    /** A critical spare (FR-08): production waits when it is missing, so falling short is acted on at once. */
    @Column(name = "critical", nullable = false)
    private boolean critical;

    @Column(name = "preferred_supplier_id")
    private UUID preferredSupplierId;

    @OptimisticLock(excluded = true)
    @Column(name = "quantity_on_hand", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantityOnHand = Quantities.ZERO;

    @OptimisticLock(excluded = true)
    @Column(name = "quantity_reserved", nullable = false, precision = 12, scale = 3)
    private BigDecimal quantityReserved = Quantities.ZERO;

    @OptimisticLock(excluded = true)
    @Column(name = "average_unit_cost", nullable = false, precision = 14, scale = 4)
    private BigDecimal averageUnitCost = Quantities.unitCost(BigDecimal.ZERO);

    protected SparePart() {
    }

    public SparePart(PartDetails details) {
        change(details);
    }

    /** Part numbers are compared and stored in upper case, so "brg-6204" and "BRG-6204" are the same part. */
    public static String normalizePartNumber(String partNumber) {
        return partNumber == null ? null : partNumber.trim().toUpperCase(Locale.ROOT);
    }

    public void change(PartDetails details) {
        Objects.requireNonNull(details, "details");
        partNumber = details.partNumber();
        name = details.name();
        description = details.description();
        category = details.category();
        unit = details.unit();
        storageLocation = details.storageLocation();
        minimumStock = details.minimumStock();
        maximumStock = details.maximumStock();
        reorderQuantity = details.reorderQuantity();
        active = details.active();
        critical = details.critical();
        preferredSupplierId = details.supplierId();
    }

    /** On hand and not reserved for any work order. */
    public BigDecimal available() {
        return quantityOnHand.subtract(quantityReserved);
    }

    /** Active and what is available is at or below the reorder level (out of stock counts as low). */
    public boolean isLowStock() {
        return active && available().compareTo(minimumStock) <= 0;
    }

    /** An active critical spare of which less than the minimum is available (FR-10: CRITICAL_STOCK_LOW). */
    public boolean isCriticallyShort() {
        return active && critical && available().compareTo(minimumStock) < 0;
    }

    /**
     * How much to order (FR-08): what fills the store up to its maximum, counting what is on order. Without a maximum it
     * is the usual reorder quantity, or what is missing up to the minimum if that is more, less what is on order.
     *
     * @param onOrder ordered and not here yet
     */
    public BigDecimal suggestedOrder(BigDecimal onOrder) {
        BigDecimal wanted;
        if (maximumStock != null) {
            wanted = maximumStock.subtract(quantityOnHand);
        } else {
            BigDecimal missing = minimumStock.subtract(available()).max(BigDecimal.ZERO);
            wanted = reorderQuantity == null ? missing : reorderQuantity.max(missing);
        }
        return Quantities.quantity(wanted.subtract(onOrder).max(BigDecimal.ZERO));
    }

    /**
     * Stock received at {@code unitCost} (US-09.1). The average cost becomes the weighted average of the stock on
     * hand and the receipt: {@code (onHand * average + quantity * unitCost) / (onHand + quantity)}.
     */
    public void receive(BigDecimal quantity, BigDecimal unitCost) {
        requireActive("receive stock for");
        addAtCost(Quantities.positive(quantity, "quantity"), unitCost);
    }

    /**
     * Corrects the quantity on hand after a count, damage or loss; the average cost stays. Stock reserved for work
     * orders cannot be adjusted away.
     *
     * @param change positive adds, negative removes
     */
    public void adjust(BigDecimal change) {
        Objects.requireNonNull(change, "change");
        if (change.signum() == 0) {
            throw new IllegalArgumentException("An adjustment changes the quantity");
        }
        BigDecimal delta = Quantities.quantity(change);
        if (delta.signum() < 0) {
            requireAvailable(delta.negate(), "remove");
        }
        quantityOnHand = quantityOnHand.add(delta);
    }

    /** Holds stock for a work order (US-09.2); it is no longer available to others. */
    public void reserve(BigDecimal quantity) {
        requireActive("reserve");
        BigDecimal amount = Quantities.positive(quantity, "quantity");
        requireAvailable(amount, "reserve");
        quantityReserved = quantityReserved.add(amount);
    }

    /** Gives held stock free again. */
    public void release(BigDecimal quantity) {
        BigDecimal amount = Quantities.positive(quantity, "quantity");
        if (amount.compareTo(quantityReserved) > 0) {
            throw new IllegalStateException("Cannot release " + amount + " " + unit + " of " + partNumber + "; only "
                    + quantityReserved + " is reserved");
        }
        quantityReserved = quantityReserved.subtract(amount);
    }

    /**
     * Takes stock out for a work order: {@code fromReservation} of it was held for that order, the rest must be
     * available.
     *
     * @return what the issued quantity costs at the average cost
     */
    public BigDecimal issue(BigDecimal quantity, BigDecimal fromReservation) {
        BigDecimal amount = Quantities.positive(quantity, "quantity");
        BigDecimal reserved = Quantities.quantity(Objects.requireNonNull(fromReservation, "fromReservation"));
        if (reserved.signum() < 0 || reserved.compareTo(amount) > 0 || reserved.compareTo(quantityReserved) > 0) {
            throw new IllegalArgumentException("fromReservation must be between 0 and the quantity and reserved");
        }
        BigDecimal extra = amount.subtract(reserved);
        if (extra.signum() > 0) {
            requireActive("issue more than was reserved of");
            requireAvailable(extra, "issue");
        }
        quantityReserved = quantityReserved.subtract(reserved);
        quantityOnHand = quantityOnHand.subtract(amount);
        return Quantities.money(amount.multiply(averageUnitCost));
    }

    /** Stock given back from a work order, at the cost it was issued at; counts into the average like a receipt. */
    public void giveBack(BigDecimal quantity, BigDecimal unitCost) {
        addAtCost(Quantities.positive(quantity, "quantity"), unitCost);
    }

    private void addAtCost(BigDecimal amount, BigDecimal unitCost) {
        Objects.requireNonNull(unitCost, "unitCost");
        if (unitCost.signum() < 0) {
            throw new IllegalArgumentException("unitCost must not be negative");
        }
        BigDecimal total = quantityOnHand.add(amount);
        averageUnitCost = quantityOnHand.multiply(averageUnitCost).add(amount.multiply(unitCost))
                .divide(total, Quantities.UNIT_COST_SCALE, RoundingMode.HALF_UP);
        quantityOnHand = total;
    }

    private void requireActive(String action) {
        if (!active) {
            throw new BusinessRuleException(InventoryErrorCode.PART_INACTIVE,
                    "Part " + partNumber + " is deactivated; you cannot " + action + " it.");
        }
    }

    private void requireAvailable(BigDecimal amount, String action) {
        if (amount.compareTo(available()) > 0) {
            throw new BusinessRuleException(InventoryErrorCode.STOCK_INSUFFICIENT,
                    "Not enough " + partNumber + " in stock to " + action + " " + Quantities.format(amount) + " "
                            + unit + ": " + Quantities.format(available()) + " " + unit + " available.");
        }
    }

    public String getPartNumber() {
        return partNumber;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getCategory() {
        return category;
    }

    public String getUnit() {
        return unit;
    }

    public String getStorageLocation() {
        return storageLocation;
    }

    public BigDecimal getMinimumStock() {
        return minimumStock;
    }

    public BigDecimal getMaximumStock() {
        return maximumStock;
    }

    public UUID getPreferredSupplierId() {
        return preferredSupplierId;
    }

    public BigDecimal getReorderQuantity() {
        return reorderQuantity;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isCritical() {
        return critical;
    }

    public BigDecimal getQuantityOnHand() {
        return quantityOnHand;
    }

    public BigDecimal getQuantityReserved() {
        return quantityReserved;
    }

    public BigDecimal getAverageUnitCost() {
        return averageUnitCost;
    }

    /** The value of the stock on hand at the average cost. */
    public BigDecimal stockValue() {
        return Quantities.money(quantityOnHand.multiply(averageUnitCost));
    }
}
