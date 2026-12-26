package com.workix.analytics.internal.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;

/** How figures are rounded: hours and money to two decimals, percentages to one. */
public final class Amounts {

    private static final BigDecimal MILLIS_PER_HOUR = BigDecimal.valueOf(Duration.ofHours(1).toMillis());

    private Amounts() {
    }

    public static BigDecimal hours(Duration duration) {
        return BigDecimal.valueOf(duration.toMillis()).divide(MILLIS_PER_HOUR, 2, RoundingMode.HALF_UP);
    }

    public static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    /** From the exact duration, not from the rounded hours. */
    public static BigDecimal cost(Duration duration, BigDecimal perHour) {
        return BigDecimal.valueOf(duration.toMillis()).multiply(perHour)
                .divide(MILLIS_PER_HOUR, 2, RoundingMode.HALF_UP);
    }

    public static BigDecimal percent(long part, long whole) {
        return BigDecimal.valueOf(part).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(whole), 1, RoundingMode.HALF_UP);
    }
}
