package com.workix.organization.internal.domain;

import com.workix.organization.OrganizationErrorCode;
import com.workix.organization.internal.domain.SettingsValues.PriorityWeights;
import com.workix.organization.internal.domain.SettingsValues.RecommendationThresholds;
import com.workix.organization.internal.domain.SettingsValues.WorkingHours;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;

/**
 * The organization's configurable values (FR-01): time zone, currency, working calendar, priority weights,
 * thresholds, rates and lead times. One row per organization, created at registration with the specification's
 * defaults. The database repeats every range check.
 */
@Entity
@Table(name = "organization_settings")
public class OrganizationSettings extends OrganizationOwnedEntity {

    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "working_hours_monday", nullable = false, precision = 4, scale = 2)
    private BigDecimal workingHoursMonday;

    @Column(name = "working_hours_tuesday", nullable = false, precision = 4, scale = 2)
    private BigDecimal workingHoursTuesday;

    @Column(name = "working_hours_wednesday", nullable = false, precision = 4, scale = 2)
    private BigDecimal workingHoursWednesday;

    @Column(name = "working_hours_thursday", nullable = false, precision = 4, scale = 2)
    private BigDecimal workingHoursThursday;

    @Column(name = "working_hours_friday", nullable = false, precision = 4, scale = 2)
    private BigDecimal workingHoursFriday;

    @Column(name = "working_hours_saturday", nullable = false, precision = 4, scale = 2)
    private BigDecimal workingHoursSaturday;

    @Column(name = "working_hours_sunday", nullable = false, precision = 4, scale = 2)
    private BigDecimal workingHoursSunday;

    @Column(name = "priority_weight_criticality", nullable = false, precision = 3, scale = 2)
    private BigDecimal priorityWeightCriticality;

    @Column(name = "priority_weight_severity", nullable = false, precision = 3, scale = 2)
    private BigDecimal priorityWeightSeverity;

    @Column(name = "priority_weight_impact", nullable = false, precision = 3, scale = 2)
    private BigDecimal priorityWeightImpact;

    @Column(name = "priority_weight_safety", nullable = false, precision = 3, scale = 2)
    private BigDecimal priorityWeightSafety;

    @Column(name = "priority_weight_urgency", nullable = false, precision = 3, scale = 2)
    private BigDecimal priorityWeightUrgency;

    @Column(name = "repeat_failure_threshold", nullable = false)
    private int repeatFailureThreshold;

    @Column(name = "repeat_failure_window_days", nullable = false)
    private int repeatFailureWindowDays;

    @Column(name = "default_downtime_cost_per_hour", nullable = false, precision = 14, scale = 2)
    private BigDecimal defaultDowntimeCostPerHour;

    @Column(name = "labor_rate_per_hour", nullable = false, precision = 14, scale = 2)
    private BigDecimal laborRatePerHour;

    @Column(name = "pm_lead_time_days", nullable = false)
    private int pmLeadTimeDays;

    @Column(name = "pm_grace_period_days", nullable = false)
    private int pmGracePeriodDays;

    @Column(name = "rec_pm_overdue_days", nullable = false)
    private int recPmOverdueDays;

    @Column(name = "rec_comparison_window_days", nullable = false)
    private int recComparisonWindowDays;

    @Column(name = "rec_mtbf_decline_percent", nullable = false)
    private int recMtbfDeclinePercent;

    @Column(name = "rec_mttr_increase_percent", nullable = false)
    private int recMttrIncreasePercent;

    @Column(name = "rec_min_events_per_window", nullable = false)
    private int recMinEventsPerWindow;

    @Column(name = "rec_repeated_corrective_count", nullable = false)
    private int recRepeatedCorrectiveCount;

    @Column(name = "rec_repeated_corrective_days", nullable = false)
    private int recRepeatedCorrectiveDays;

    @Column(name = "rec_monthly_downtime_cost_threshold", precision = 14, scale = 2)
    private BigDecimal recMonthlyDowntimeCostThreshold;

    @Column(name = "meter_based_operating_time", nullable = false)
    private boolean meterBasedOperatingTime;

    protected OrganizationSettings() {
    }

    public OrganizationSettings(SettingsValues values) {
        apply(values);
    }

    /**
     * Replaces every value. Bean Validation has already checked each value's range; this checks the rules that span
     * several values.
     *
     * @throws BusinessRuleException {@code PRIORITY_WEIGHTS_MUST_TOTAL_ONE}
     */
    public void apply(SettingsValues values) {
        PriorityWeights weights = values.priorityWeights();
        if (weights.total().compareTo(BigDecimal.ONE) != 0) {
            throw new BusinessRuleException(OrganizationErrorCode.PRIORITY_WEIGHTS_MUST_TOTAL_ONE,
                    "The priority weights must add up to exactly 1.00 (they add up to "
                            + weights.total().stripTrailingZeros().toPlainString() + ").");
        }
        timeZone = values.timeZone();
        currency = values.currency();
        WorkingHours hours = values.workingHours();
        workingHoursMonday = hours.monday();
        workingHoursTuesday = hours.tuesday();
        workingHoursWednesday = hours.wednesday();
        workingHoursThursday = hours.thursday();
        workingHoursFriday = hours.friday();
        workingHoursSaturday = hours.saturday();
        workingHoursSunday = hours.sunday();
        priorityWeightCriticality = weights.criticality();
        priorityWeightSeverity = weights.severity();
        priorityWeightImpact = weights.impact();
        priorityWeightSafety = weights.safety();
        priorityWeightUrgency = weights.urgency();
        repeatFailureThreshold = values.repeatFailureThreshold();
        repeatFailureWindowDays = values.repeatFailureWindowDays();
        defaultDowntimeCostPerHour = values.defaultDowntimeCostPerHour();
        laborRatePerHour = values.laborRatePerHour();
        pmLeadTimeDays = values.pmLeadTimeDays();
        pmGracePeriodDays = values.pmGracePeriodDays();
        RecommendationThresholds recommendations = values.recommendations();
        recPmOverdueDays = recommendations.pmOverdueDays();
        recComparisonWindowDays = recommendations.comparisonWindowDays();
        recMtbfDeclinePercent = recommendations.mtbfDeclinePercent();
        recMttrIncreasePercent = recommendations.mttrIncreasePercent();
        recMinEventsPerWindow = recommendations.minEventsPerWindow();
        recRepeatedCorrectiveCount = recommendations.repeatedCorrectiveCount();
        recRepeatedCorrectiveDays = recommendations.repeatedCorrectiveDays();
        recMonthlyDowntimeCostThreshold = recommendations.monthlyDowntimeCostThreshold();
        meterBasedOperatingTime = values.meterBasedOperatingTime();
    }

    public SettingsValues values() {
        return new SettingsValues(timeZone, currency,
                new WorkingHours(workingHoursMonday, workingHoursTuesday, workingHoursWednesday,
                        workingHoursThursday, workingHoursFriday, workingHoursSaturday, workingHoursSunday),
                new PriorityWeights(priorityWeightCriticality, priorityWeightSeverity, priorityWeightImpact,
                        priorityWeightSafety, priorityWeightUrgency),
                repeatFailureThreshold, repeatFailureWindowDays, defaultDowntimeCostPerHour, laborRatePerHour,
                pmLeadTimeDays, pmGracePeriodDays,
                new RecommendationThresholds(recPmOverdueDays, recComparisonWindowDays, recMtbfDeclinePercent,
                        recMttrIncreasePercent, recMinEventsPerWindow, recRepeatedCorrectiveCount,
                        recRepeatedCorrectiveDays, recMonthlyDowntimeCostThreshold),
                meterBasedOperatingTime);
    }
}
