package com.workix.equipment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One reading of an hour meter.
 *
 * @param reading      what the meter showed
 * @param runningHours hours the equipment ran according to all its meters: it keeps counting when a meter is
 *                     replaced, so only this value may be subtracted or compared between readings
 */
public record MeterPoint(Instant readAt, BigDecimal reading, BigDecimal runningHours) {

    public MeterPoint {
        Objects.requireNonNull(readAt, "readAt");
        Objects.requireNonNull(reading, "reading");
        Objects.requireNonNull(runningHours, "runningHours");
    }
}
