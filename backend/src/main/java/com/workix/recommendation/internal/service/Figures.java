package com.workix.recommendation.internal.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Collection;

/** Rounding and formatting shared by the rules, so their evidence reads alike. */
final class Figures {

    private static final BigDecimal SECONDS_PER_HOUR = BigDecimal.valueOf(3600);

    private Figures() {
    }

    /** With one decimal, like the reliability reports show them. */
    static BigDecimal hours(Duration duration) {
        return BigDecimal.valueOf(duration.toSeconds()).divide(SECONDS_PER_HOUR, 1, RoundingMode.HALF_UP);
    }

    /** How much {@code part} is of {@code whole}, with one decimal; {@code whole} is not zero. */
    static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, 1, RoundingMode.HALF_UP);
    }

    /** With one decimal; zero without numbers. */
    static BigDecimal average(Collection<Long> numbers) {
        return numbers.isEmpty() ? BigDecimal.ZERO
                : BigDecimal.valueOf(numbers.stream().mapToLong(Long::longValue).sum())
                        .divide(BigDecimal.valueOf(numbers.size()), 1, RoundingMode.HALF_UP);
    }

    /** For example "1 hour" or "2.5 hours". */
    static String hoursText(BigDecimal hours) {
        return plain(hours) + (hours.compareTo(BigDecimal.ONE) == 0 ? " hour" : " hours");
    }

    /** For example "1250.5"; no trailing zeros. */
    static String plain(BigDecimal value) {
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }
}
