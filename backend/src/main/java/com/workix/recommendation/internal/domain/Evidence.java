package com.workix.recommendation.internal.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Why a rule recommends something (FR-10): the values it measured, the thresholds they passed and the records behind
 * them. Stored as JSON with the recommendation, so it still shows what was true then.
 */
public record Evidence(List<Metric> metrics, List<Metric> thresholds, List<LinkedRecord> records) {

    /** Records shown at most; the metrics always count all of them. */
    public static final int MAX_RECORDS = 20;

    public Evidence {
        metrics = List.copyOf(metrics);
        thresholds = List.copyOf(thresholds);
        records = records.size() > MAX_RECORDS ? List.copyOf(records.subList(0, MAX_RECORDS)) : List.copyOf(records);
    }

    /**
     * A number with its meaning, for example "Failures in the window: 4".
     *
     * @param unit for example days; empty for a plain count
     */
    public record Metric(String label, BigDecimal value, String unit) {

        /** Equal numbers are written the same way, so unchanged evidence is recognised after it was stored. */
        public Metric {
            Objects.requireNonNull(label, "label");
            value = value.stripTrailingZeros();
            if (value.scale() < 0) {
                value = value.setScale(0);
            }
        }

        public static Metric of(String label, long value, String unit) {
            return new Metric(label, BigDecimal.valueOf(value), unit);
        }
    }

    public enum RecordType {
        FAILURE_REPORT,
        INVESTIGATION,
        WORK_ORDER,
        MAINTENANCE_SCHEDULE,
        SPARE_PART
    }

    /**
     * A record behind the finding.
     *
     * @param label how people know it, for example FR-000042
     * @param note  what it has to do with it; can be empty
     * @param at    when it happened; can be empty
     */
    public record LinkedRecord(RecordType type, UUID id, String label, String note, Instant at) {
    }
}
