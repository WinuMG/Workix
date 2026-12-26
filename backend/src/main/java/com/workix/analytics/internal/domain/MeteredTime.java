package com.workix.analytics.internal.domain;

import com.workix.equipment.MeterTrack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

/**
 * Operating time from the hour meter (FR-09, US-12.5): the meter difference over the time the equipment was in service
 * in the period. The readings cover that time when the meter was read on or before its first day and on or after its
 * last day. Hours at a moment between two readings are worked out from both; when the meter was only read later on the
 * first day, or earlier on the last day, that reading counts.
 */
final class MeteredTime {

    private static final BigDecimal MILLIS_PER_HOUR = BigDecimal.valueOf(Duration.ofHours(1).toMillis());

    private MeteredTime() {
    }

    /** @return empty when the readings do not cover {@code span} */
    static Optional<Duration> in(TimeSpan span, MeterTrack track, ZoneId zone) {
        if (track == null || span.isEmpty()) {
            return Optional.empty();
        }
        LocalDate firstDay = LocalDate.ofInstant(span.start(), zone);
        // The end is not part of the span: midnight still belongs to the day before.
        LocalDate lastDay = LocalDate.ofInstant(span.end().minusMillis(1), zone);
        Instant firstRead = track.first().readAt();
        Instant lastRead = track.last().readAt();
        if (LocalDate.ofInstant(firstRead, zone).isAfter(firstDay)
                || LocalDate.ofInstant(lastRead, zone).isBefore(lastDay)) {
            return Optional.empty();
        }
        Instant from = firstRead.isAfter(span.start()) ? firstRead : span.start();
        Instant to = lastRead.isBefore(span.end()) ? lastRead : span.end();
        if (!to.isAfter(from)) {
            // One reading on a one-day period has nothing to be compared with.
            return Optional.empty();
        }
        BigDecimal hours = track.runningHoursAt(to).orElseThrow().subtract(track.runningHoursAt(from).orElseThrow());
        return Optional.of(Duration.ofMillis(
                hours.multiply(MILLIS_PER_HOUR).setScale(0, RoundingMode.HALF_UP).longValueExact()));
    }
}
