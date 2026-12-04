package com.workix.inventory.internal.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** Scales and checks shared by the stock records: quantities have three decimals, unit costs four, money two. */
public final class Quantities {

    public static final int QUANTITY_SCALE = 3;
    public static final int UNIT_COST_SCALE = 4;
    public static final int MONEY_SCALE = 2;

    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(QUANTITY_SCALE);

    private Quantities() {
    }

    /** A quantity greater than zero, at the stored scale. */
    public static BigDecimal positive(BigDecimal quantity, String name) {
        Objects.requireNonNull(quantity, name);
        if (quantity.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be greater than zero, was " + quantity);
        }
        return quantity(quantity);
    }

    public static BigDecimal quantity(BigDecimal value) {
        return value.setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal unitCost(BigDecimal value) {
        return value.setScale(UNIT_COST_SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    /** For messages: {@code 2.500} becomes {@code 2.5}. */
    public static String format(BigDecimal quantity) {
        return quantity.stripTrailingZeros().toPlainString();
    }
}
