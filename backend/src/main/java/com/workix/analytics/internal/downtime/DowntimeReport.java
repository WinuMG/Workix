package com.workix.analytics.internal.downtime;

import com.workix.equipment.EquipmentDowntimeCost.DowntimeCost;
import com.workix.failureanalysis.FailureCategory;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Downtime in a period (US-12.6), in total and grouped four ways. Every grouping covers the same downtime, so the
 * hours of each add up to the total.
 *
 * @param byEquipment       most downtime first
 * @param byDepartment      most downtime first
 * @param byFailureCategory most downtime first
 * @param byMonth           every calendar month of the period in order, also the ones without downtime
 */
public record DowntimeReport(Period period, Instant calculatedAt, Figures total, List<EquipmentDowntime> byEquipment,
        List<DepartmentDowntime> byDepartment, List<CategoryDowntime> byFailureCategory,
        List<MonthDowntime> byMonth) {

    /** Whole days in the organization's time zone (FR-09), {@code from} and {@code to} included. */
    public record Period(LocalDate from, LocalDate to, ZoneId zone) {

        Instant start() {
            return from.atStartOfDay(zone).toInstant();
        }

        Instant end() {
            return to.plusDays(1).atStartOfDay(zone).toInstant();
        }
    }

    /**
     * @param events how many downtime events touch the period; an event in two months counts in both
     * @param cost   unplanned downtime multiplied by the cost per hour of the equipment that was down
     */
    public record Figures(Duration planned, Duration unplanned, int events, BigDecimal cost) {

        private static final BigDecimal SECONDS_PER_HOUR = BigDecimal.valueOf(3600);

        public Duration total() {
            return planned.plus(unplanned);
        }

        /** Hours with two decimals. */
        public static BigDecimal hours(Duration duration) {
            return BigDecimal.valueOf(duration.toSeconds()).divide(SECONDS_PER_HOUR, 2, RoundingMode.HALF_UP);
        }

        static BigDecimal cost(Duration duration, BigDecimal perHour) {
            return BigDecimal.valueOf(duration.toSeconds()).multiply(perHour)
                    .divide(SECONDS_PER_HOUR, MathContext.DECIMAL128);
        }
    }

    public record EquipmentDowntime(UUID equipmentId, String assetCode, String name, DowntimeCost costPerHour,
            Figures figures) {
    }

    /** @param departmentId empty for equipment without a department */
    public record DepartmentDowntime(UUID departmentId, String name, Figures figures) {
    }

    /** @param category empty for downtime that is not linked to a breakdown report */
    public record CategoryDowntime(FailureCategory category, Figures figures) {
    }

    public record MonthDowntime(YearMonth month, Figures figures) {
    }
}
