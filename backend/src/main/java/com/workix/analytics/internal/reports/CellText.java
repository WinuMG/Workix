package com.workix.analytics.internal.reports;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** How the values of a report are written. Moments are in the factory's time zone. */
final class CellText {

    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ZoneId zone;

    CellText(ZoneId zone) {
        this.zone = zone;
    }

    String of(Object value) {
        return switch (value) {
            case null -> "";
            case Instant moment -> MOMENT.format(moment.atZone(zone));
            case BigDecimal number -> number.toPlainString();
            default -> value.toString();
        };
    }

    /** {@code WAITING_FOR_PARTS} becomes "Waiting for parts"; {@code null} stays {@code null}. */
    static String words(Object constant) {
        if (constant == null) {
            return null;
        }
        String lower = constant.toString().replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
