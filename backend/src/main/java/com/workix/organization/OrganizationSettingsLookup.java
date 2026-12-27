package com.workix.organization;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.Map;

/**
 * Read access to the current organization's settings for other modules (specification 8.2). An organization that
 * has no settings yet uses the specification's defaults.
 */
public interface OrganizationSettingsLookup {

    /** The factory's time zone, for "today" and local times (FR-01). */
    ZoneId timeZone();

    /** The working calendar (FR-09): hours the equipment is meant to run on each weekday, 0 to 24; all seven days. */
    Map<DayOfWeek, BigDecimal> workingHours();

    /** The currency of every amount, an ISO 4217 code (FR-01). */
    String currency();

    /** What an hour of maintenance work costs, in {@link #currency()} (US-12.1); 0 until it is set. */
    BigDecimal laborRatePerHour();

    /** The weights of the priority score (FR-07); they add up to exactly 1.00. */
    PriorityWeights priorityWeights();

    /**
     * How many failures of the same equipment and category within {@link #repeatFailureWindowDays()} count as a
     * repeat failure that must be investigated (US-10.1, default 3).
     */
    int repeatFailureThreshold();

    /** The window, in days, in which {@link #repeatFailureThreshold()} failures make a repeat failure (default 30). */
    int repeatFailureWindowDays();

    /** How many days before its due date a preventive work order is created (FR-03, default 7). */
    int pmLeadTimeDays();

    /** How many days after its due date preventive maintenance counts as overdue (FR-03, default 0). */
    int pmGracePeriodDays();

    /**
     * Whether operating time is the hour-meter difference where readings cover the period, instead of scheduled time
     * minus downtime (FR-09, US-12.5; default no).
     */
    boolean meterBasedOperatingTime();

    /** The thresholds of the recommendation rules (FR-10). */
    RecommendationThresholds recommendationThresholds();

    /**
     * Thresholds of the recommendation rules (FR-10).
     *
     * @param pmOverdueDays                PM_OVERDUE: overdue by more than this many days (default 3)
     * @param comparisonWindowDays         how long the two periods are that trends compare (default 90)
     * @param mtbfDeclinePercent           MTBF_DECLINING: at least this much lower (default 20)
     * @param mttrIncreasePercent          MTTR_INCREASING: at least this much higher (default 20)
     * @param minEventsPerWindow           failures or repairs each period needs before it is compared (default 3)
     * @param repeatedCorrectiveCount      REPEATED_CORRECTIVE: at least this many corrective orders (default 3)
     * @param repeatedCorrectiveDays       within this many days (default 60)
     * @param monthlyDowntimeCostThreshold HIGH_DOWNTIME_COST: above this cost a month; {@code null} turns the rule off
     */
    record RecommendationThresholds(int pmOverdueDays, int comparisonWindowDays, int mtbfDeclinePercent,
            int mttrIncreasePercent, int minEventsPerWindow, int repeatedCorrectiveCount, int repeatedCorrectiveDays,
            BigDecimal monthlyDowntimeCostThreshold) {
    }

    /** Weights of the five priority factors (FR-07): equipment criticality, severity, impact, safety, urgency. */
    record PriorityWeights(BigDecimal criticality, BigDecimal severity, BigDecimal impact, BigDecimal safety,
            BigDecimal urgency) {
    }
}
