package com.workix.inventory.internal.domain;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

/**
 * What describes a spare part, as opposed to its stock. Text is trimmed (blank becomes empty), the part number and
 * the unit are stored in upper case.
 *
 * @param minimumStock    the reorder level; zero when none is set
 * @param reorderQuantity how much is usually ordered; empty when not set
 * @param critical        a critical spare (FR-08): production waits when it is missing
 */
public record PartDetails(String partNumber, String name, String description, String category, String unit,
        String storageLocation, BigDecimal minimumStock, BigDecimal reorderQuantity, boolean active,
        boolean critical) {

    public PartDetails {
        partNumber = SparePart.normalizePartNumber(Objects.requireNonNull(partNumber, "partNumber"));
        name = Objects.requireNonNull(blankToNull(name), "name");
        description = blankToNull(description);
        category = blankToNull(category);
        unit = Objects.requireNonNull(blankToNull(unit), "unit").toUpperCase(Locale.ROOT);
        storageLocation = blankToNull(storageLocation);
        minimumStock = Quantities.quantity(minimumStock == null ? BigDecimal.ZERO : minimumStock);
        if (minimumStock.signum() < 0) {
            throw new IllegalArgumentException("minimumStock must not be negative");
        }
        reorderQuantity = reorderQuantity == null ? null : Quantities.positive(reorderQuantity, "reorderQuantity");
        if (partNumber.isEmpty()) {
            throw new IllegalArgumentException("partNumber is required");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
