package com.workix.recommendation.internal.domain;

import com.workix.recommendation.ReviewOutcome;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;

/**
 * The measure of a rule before a recommendation was found and after it was completed (US-13.4).
 *
 * @param measure what was measured, for example "Mean time between failures"
 * @param unit    empty for a plain count
 * @param before  empty, like {@code after}, when one of the two could not be measured
 * @param better  which direction is an improvement
 * @param note    what one should know about the numbers, or why there are none; can be empty
 */
public record Comparison(String measure, String unit, BigDecimal before, BigDecimal after, Better better,
        String note) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public enum Better {
        HIGHER,
        LOWER
    }

    public Comparison {
        Objects.requireNonNull(measure, "measure");
        Objects.requireNonNull(better, "better");
        if ((before == null) != (after == null)) {
            throw new IllegalArgumentException("Both values or none");
        }
        before = before == null ? null : before.setScale(2, RoundingMode.HALF_UP);
        after = after == null ? null : after.setScale(2, RoundingMode.HALF_UP);
    }

    public static Comparison lowerIsBetter(String measure, String unit, BigDecimal before, BigDecimal after) {
        return new Comparison(measure, unit, before, after, Better.LOWER, null);
    }

    /** There is nothing to compare; a manager judges without a suggestion. */
    public static Comparison notMeasured(String measure, String why) {
        return new Comparison(measure, null, null, null, Better.LOWER, why);
    }

    /**
     * What the numbers suggest. A difference smaller than {@code noChangePercent} of the value before is no change:
     * these figures always move a little.
     *
     * @return empty when it could not be measured
     */
    public Optional<ReviewOutcome> suggestion(int noChangePercent) {
        if (before == null) {
            return Optional.empty();
        }
        BigDecimal change = after.subtract(before);
        if (change.signum() == 0 || change.abs().multiply(HUNDRED)
                .compareTo(before.abs().multiply(BigDecimal.valueOf(noChangePercent))) < 0) {
            return Optional.of(ReviewOutcome.NO_CHANGE);
        }
        return Optional.of(change.signum() > 0 == (better == Better.HIGHER) ? ReviewOutcome.IMPROVED
                : ReviewOutcome.WORSE);
    }
}
