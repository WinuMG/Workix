package com.workix.maintenance.internal.domain;

import com.workix.equipment.MeterPoint;
import com.workix.equipment.MeterTrack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * When a schedule by operating hours is expected to be due (US-08.3, FR-03). The due point is fixed in running hours;
 * the day follows from how much the equipment was used in the last {@value #USAGE_DAYS} days, counted on from the
 * newest reading. Once the meter has passed the due point, the due date is the day it did.
 */
public final class OperatingHours {

    public static final int USAGE_DAYS = 30;

    /** Equipment that hardly runs has no meaningful due date; it is put this many days after the newest reading. */
    static final int FURTHEST_DAYS = 3650;

    private static final BigDecimal HOURS_PER_DAY = BigDecimal.valueOf(24);
    private static final BigDecimal MILLIS_PER_DAY = BigDecimal.valueOf(Duration.ofDays(1).toMillis());

    private OperatingHours() {
    }

    /** The moment from which usage is averaged. */
    public static Instant usageFrom(Instant now) {
        return now.minus(Duration.ofDays(USAGE_DAYS));
    }

    /**
     * @param track           the readings since {@link #usageFrom} with the last one before it
     * @param scheduledPerDay hours a day the factory works on average: used while the readings of the last 30 days do
     *                        not say how much the equipment runs
     */
    public static LocalDate expectedDueDate(MeterTrack track, BigDecimal dueHours, Instant now, ZoneId zone,
            BigDecimal scheduledPerDay) {
        MeterPoint last = track.last();
        Instant reached = track.reachedAt(dueHours).orElse(null);
        if (reached != null) {
            return LocalDate.ofInstant(reached, zone);
        }
        LocalDate lastRead = LocalDate.ofInstant(last.readAt(), zone);
        BigDecimal perDay = averagePerDay(track, now, scheduledPerDay);
        BigDecimal remaining = dueHours.subtract(last.runningHours());
        if (perDay.signum() <= 0
                || remaining.compareTo(perDay.multiply(BigDecimal.valueOf(FURTHEST_DAYS))) >= 0) {
            return lastRead.plusDays(FURTHEST_DAYS);
        }
        // From the moment of the reading, not from its day: read in the evening, half a day's use is due tomorrow.
        long millis = remaining.multiply(MILLIS_PER_DAY).divide(perDay, 0, RoundingMode.DOWN).longValueExact();
        return LocalDate.ofInstant(last.readAt().plusMillis(millis), zone);
    }

    /** Average hours a day over the last 30 days, as far as the readings tell; never more than 24. */
    static BigDecimal averagePerDay(MeterTrack track, Instant now, BigDecimal scheduledPerDay) {
        Instant from = usageFrom(now);
        MeterPoint last = track.last();
        Instant start = track.first().readAt().isAfter(from) ? track.first().readAt() : from;
        long millis = Duration.between(start, last.readAt()).toMillis();
        // Less than a day says little about a month: a reading in the morning and one at noon would mean 24 hours.
        if (millis < Duration.ofDays(1).toMillis()) {
            return scheduledPerDay;
        }
        BigDecimal ran = last.runningHours().subtract(track.runningHoursAt(start).orElseThrow());
        return ran.multiply(MILLIS_PER_DAY).divide(BigDecimal.valueOf(millis), 4, RoundingMode.HALF_UP)
                .min(HOURS_PER_DAY);
    }
}
