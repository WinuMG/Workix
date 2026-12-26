package com.workix.equipment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Readings of one hour meter, oldest first, and what they say about the time in between. Between two readings the
 * equipment is taken to have run evenly; before the first and after the last reading nothing is known.
 */
public record MeterTrack(List<MeterPoint> points) {

    private static final int SCALE = 4;

    public MeterTrack {
        points = List.copyOf(points);
        if (points.isEmpty()) {
            throw new IllegalArgumentException("A track needs at least one reading");
        }
    }

    public MeterPoint first() {
        return points.getFirst();
    }

    public MeterPoint last() {
        return points.getLast();
    }

    /** The running hours at {@code moment}; empty before the first and after the last reading. */
    public Optional<BigDecimal> runningHoursAt(Instant moment) {
        if (moment.isBefore(first().readAt()) || moment.isAfter(last().readAt())) {
            return Optional.empty();
        }
        MeterPoint before = first();
        for (MeterPoint point : points) {
            if (point.readAt().equals(moment)) {
                return Optional.of(point.runningHours());
            }
            if (point.readAt().isAfter(moment)) {
                return Optional.of(between(before, point, moment));
            }
            before = point;
        }
        return Optional.of(before.runningHours());
    }

    /**
     * When the running hours came to {@code hours}: the reading that showed it, or the moment in between two
     * readings. Empty when they are still below it. When even the first reading is above it, that reading's moment.
     */
    public Optional<Instant> reachedAt(BigDecimal hours) {
        MeterPoint before = null;
        for (MeterPoint point : points) {
            if (point.runningHours().compareTo(hours) >= 0) {
                return Optional.of(before == null ? point.readAt() : crossing(before, point, hours));
            }
            before = point;
        }
        return Optional.empty();
    }

    private static BigDecimal between(MeterPoint before, MeterPoint after, Instant moment) {
        BigDecimal ran = after.runningHours().subtract(before.runningHours());
        return before.runningHours().add(ran.multiply(millis(before.readAt(), moment))
                .divide(millis(before.readAt(), after.readAt()), SCALE, RoundingMode.HALF_UP));
    }

    private static Instant crossing(MeterPoint before, MeterPoint after, BigDecimal hours) {
        BigDecimal ran = after.runningHours().subtract(before.runningHours());
        return before.readAt().plusMillis(hours.subtract(before.runningHours())
                .multiply(millis(before.readAt(), after.readAt()))
                .divide(ran, 0, RoundingMode.HALF_UP).longValueExact());
    }

    private static BigDecimal millis(Instant from, Instant to) {
        return BigDecimal.valueOf(Duration.between(from, to).toMillis());
    }
}
