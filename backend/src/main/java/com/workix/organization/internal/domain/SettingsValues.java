package com.workix.organization.internal.domain;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Every organization setting (FR-01 and US-03.2), with the allowed ranges. The defaults are the specification's.
 * Money is in the organization's {@code currency}.
 */
public record SettingsValues(
        @NotBlank @ValidTimeZone String timeZone,
        @NotBlank @ValidCurrency String currency,
        @NotNull @Valid WorkingHours workingHours,
        @NotNull @Valid PriorityWeights priorityWeights,
        @NotNull @Min(2) @Max(10) Integer repeatFailureThreshold,
        @NotNull @Min(7) @Max(365) Integer repeatFailureWindowDays,
        @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal defaultDowntimeCostPerHour,
        @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal laborRatePerHour,
        @NotNull @Min(0) @Max(365) Integer pmLeadTimeDays,
        @NotNull @Min(0) @Max(365) Integer pmGracePeriodDays,
        @NotNull @Valid RecommendationThresholds recommendations,
        @NotNull Boolean meterBasedOperatingTime) {

    /** Sri Lankan rupees, unless an organization chooses another currency. */
    public static final String DEFAULT_CURRENCY = "LKR";

    /** For an organization that has no settings of its own yet. */
    public static SettingsValues defaults() {
        return defaults("UTC", DEFAULT_CURRENCY);
    }

    /** The specification's defaults for a new organization. */
    public static SettingsValues defaults(String timeZone, String currency) {
        BigDecimal day = new BigDecimal("24.00");
        return new SettingsValues(timeZone, currency,
                new WorkingHours(day, day, day, day, day, day, day),
                new PriorityWeights(new BigDecimal("0.20"), new BigDecimal("0.25"), new BigDecimal("0.20"),
                        new BigDecimal("0.25"), new BigDecimal("0.10")),
                3, 30, new BigDecimal("0.00"), new BigDecimal("0.00"), 7, 0,
                new RecommendationThresholds(3, 90, 20, 20, 3, 3, 60, null),
                false);
    }

    /** Hours the equipment is meant to run on each weekday (FR-09 scheduled time; default 24 x 7). */
    public record WorkingHours(
            @NotNull @DecimalMin("0.00") @DecimalMax("24.00") @Digits(integer = 2, fraction = 2) BigDecimal monday,
            @NotNull @DecimalMin("0.00") @DecimalMax("24.00") @Digits(integer = 2, fraction = 2) BigDecimal tuesday,
            @NotNull @DecimalMin("0.00") @DecimalMax("24.00") @Digits(integer = 2, fraction = 2) BigDecimal wednesday,
            @NotNull @DecimalMin("0.00") @DecimalMax("24.00") @Digits(integer = 2, fraction = 2) BigDecimal thursday,
            @NotNull @DecimalMin("0.00") @DecimalMax("24.00") @Digits(integer = 2, fraction = 2) BigDecimal friday,
            @NotNull @DecimalMin("0.00") @DecimalMax("24.00") @Digits(integer = 2, fraction = 2) BigDecimal saturday,
            @NotNull @DecimalMin("0.00") @DecimalMax("24.00") @Digits(integer = 2, fraction = 2) BigDecimal sunday) {

        @AssertTrue(message = "at least one day must have working hours")
        boolean isAnyWorkingTime() {
            return Stream.of(monday, tuesday, wednesday, thursday, friday, saturday, sunday)
                    .filter(Objects::nonNull)
                    .anyMatch(hours -> hours.signum() > 0);
        }
    }

    /** Weights of the priority score factors (FR-07). They must add up to exactly 1.00. */
    public record PriorityWeights(
            @NotNull @DecimalMin("0.00") @DecimalMax("1.00") @Digits(integer = 1, fraction = 2) BigDecimal criticality,
            @NotNull @DecimalMin("0.00") @DecimalMax("1.00") @Digits(integer = 1, fraction = 2) BigDecimal severity,
            @NotNull @DecimalMin("0.00") @DecimalMax("1.00") @Digits(integer = 1, fraction = 2) BigDecimal impact,
            @NotNull @DecimalMin("0.00") @DecimalMax("1.00") @Digits(integer = 1, fraction = 2) BigDecimal safety,
            @NotNull @DecimalMin("0.00") @DecimalMax("1.00") @Digits(integer = 1, fraction = 2) BigDecimal urgency) {

        public BigDecimal total() {
            return criticality.add(severity).add(impact).add(safety).add(urgency);
        }
    }

    /**
     * Thresholds of the recommendation rules (FR-10).
     *
     * @param monthlyDowntimeCostThreshold HIGH_DOWNTIME_COST fires above this monthly unplanned downtime cost of one
     *                                     piece of equipment; {@code null} turns the rule off
     */
    public record RecommendationThresholds(
            @NotNull @Min(1) @Max(365) Integer pmOverdueDays,
            @NotNull @Min(30) @Max(365) Integer comparisonWindowDays,
            @NotNull @Min(1) @Max(100) Integer mtbfDeclinePercent,
            @NotNull @Min(1) @Max(1000) Integer mttrIncreasePercent,
            @NotNull @Min(1) @Max(100) Integer minEventsPerWindow,
            @NotNull @Min(2) @Max(50) Integer repeatedCorrectiveCount,
            @NotNull @Min(1) @Max(365) Integer repeatedCorrectiveDays,
            @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal monthlyDowntimeCostThreshold) {
    }

    /** Every value by a stable name, for change events. Amounts are written in plain notation. */
    public Map<String, String> asMap() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("timeZone", timeZone);
        map.put("currency", currency);
        map.put("workingHours.monday", text(workingHours.monday()));
        map.put("workingHours.tuesday", text(workingHours.tuesday()));
        map.put("workingHours.wednesday", text(workingHours.wednesday()));
        map.put("workingHours.thursday", text(workingHours.thursday()));
        map.put("workingHours.friday", text(workingHours.friday()));
        map.put("workingHours.saturday", text(workingHours.saturday()));
        map.put("workingHours.sunday", text(workingHours.sunday()));
        map.put("priorityWeights.criticality", text(priorityWeights.criticality()));
        map.put("priorityWeights.severity", text(priorityWeights.severity()));
        map.put("priorityWeights.impact", text(priorityWeights.impact()));
        map.put("priorityWeights.safety", text(priorityWeights.safety()));
        map.put("priorityWeights.urgency", text(priorityWeights.urgency()));
        map.put("repeatFailureThreshold", String.valueOf(repeatFailureThreshold));
        map.put("repeatFailureWindowDays", String.valueOf(repeatFailureWindowDays));
        map.put("defaultDowntimeCostPerHour", text(defaultDowntimeCostPerHour));
        map.put("laborRatePerHour", text(laborRatePerHour));
        map.put("pmLeadTimeDays", String.valueOf(pmLeadTimeDays));
        map.put("pmGracePeriodDays", String.valueOf(pmGracePeriodDays));
        map.put("recommendations.pmOverdueDays", String.valueOf(recommendations.pmOverdueDays()));
        map.put("recommendations.comparisonWindowDays", String.valueOf(recommendations.comparisonWindowDays()));
        map.put("recommendations.mtbfDeclinePercent", String.valueOf(recommendations.mtbfDeclinePercent()));
        map.put("recommendations.mttrIncreasePercent", String.valueOf(recommendations.mttrIncreasePercent()));
        map.put("recommendations.minEventsPerWindow", String.valueOf(recommendations.minEventsPerWindow()));
        map.put("recommendations.repeatedCorrectiveCount", String.valueOf(recommendations.repeatedCorrectiveCount()));
        map.put("recommendations.repeatedCorrectiveDays", String.valueOf(recommendations.repeatedCorrectiveDays()));
        map.put("recommendations.monthlyDowntimeCostThreshold", text(recommendations.monthlyDowntimeCostThreshold()));
        map.put("meterBasedOperatingTime", String.valueOf(meterBasedOperatingTime));
        return map;
    }

    private static String text(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }
}
