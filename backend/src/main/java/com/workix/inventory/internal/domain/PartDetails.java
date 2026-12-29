package com.workix.inventory.internal.domain;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * What describes a spare part, as opposed to its stock. Text is trimmed (blank becomes empty), the part number and
 * the unit are stored in upper case.
 *
 * @param minimumStock    the reorder level; zero when none is set
 * @param maximumStock    how much the store holds at most, at least the minimum; empty when not set
 * @param reorderQuantity how much is usually ordered; empty when not set
 * @param critical        a critical spare (FR-08): production waits when it is missing
 * @param supplierId      the preferred supplier (US-09.3); empty when there is none
 */
public record PartDetails(String partNumber, String name, String description, String category, String unit,
        String storageLocation, BigDecimal minimumStock, BigDecimal maximumStock, BigDecimal reorderQuantity,
        boolean active, boolean critical, UUID supplierId) {

    public PartDetails {
        partNumber = SparePart.normalizePartNumber(Objects.requireNonNull(partNumber, "partNumber"));
        name = Objects.requireNonNull(Text.blankToNull(name), "name");
        description = Text.blankToNull(description);
        category = Text.blankToNull(category);
        unit = Objects.requireNonNull(Text.blankToNull(unit), "unit").toUpperCase(Locale.ROOT);
        storageLocation = Text.blankToNull(storageLocation);
        minimumStock = Quantities.quantity(minimumStock == null ? BigDecimal.ZERO : minimumStock);
        if (minimumStock.signum() < 0) {
            throw new IllegalArgumentException("minimumStock must not be negative");
        }
        maximumStock = maximumStock == null ? null : Quantities.positive(maximumStock, "maximumStock");
        if (maximumStock != null && maximumStock.compareTo(minimumStock) < 0) {
            throw new IllegalArgumentException("maximumStock must not be below minimumStock");
        }
        reorderQuantity = reorderQuantity == null ? null : Quantities.positive(reorderQuantity, "reorderQuantity");
        if (partNumber.isEmpty()) {
            throw new IllegalArgumentException("partNumber is required");
        }
    }
}
