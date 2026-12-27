package com.workix.organization.internal.service;

import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;

@Service
class OrganizationSettingsLookupService implements OrganizationSettingsLookup {

    private final OrganizationSettingsRepository settings;

    OrganizationSettingsLookupService(OrganizationSettingsRepository settings) {
        this.settings = settings;
    }

    @Override
    @Transactional(readOnly = true)
    public ZoneId timeZone() {
        return ZoneId.of(current().timeZone());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<DayOfWeek, BigDecimal> workingHours() {
        SettingsValues.WorkingHours hours = current().workingHours();
        Map<DayOfWeek, BigDecimal> calendar = new EnumMap<>(DayOfWeek.class);
        calendar.put(DayOfWeek.MONDAY, hours.monday());
        calendar.put(DayOfWeek.TUESDAY, hours.tuesday());
        calendar.put(DayOfWeek.WEDNESDAY, hours.wednesday());
        calendar.put(DayOfWeek.THURSDAY, hours.thursday());
        calendar.put(DayOfWeek.FRIDAY, hours.friday());
        calendar.put(DayOfWeek.SATURDAY, hours.saturday());
        calendar.put(DayOfWeek.SUNDAY, hours.sunday());
        return calendar;
    }

    @Override
    @Transactional(readOnly = true)
    public String currency() {
        return current().currency();
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal laborRatePerHour() {
        return current().laborRatePerHour();
    }

    @Override
    @Transactional(readOnly = true)
    public PriorityWeights priorityWeights() {
        SettingsValues.PriorityWeights weights = current().priorityWeights();
        return new PriorityWeights(weights.criticality(), weights.severity(), weights.impact(), weights.safety(),
                weights.urgency());
    }

    @Override
    @Transactional(readOnly = true)
    public int pmLeadTimeDays() {
        return current().pmLeadTimeDays();
    }

    @Override
    @Transactional(readOnly = true)
    public int pmGracePeriodDays() {
        return current().pmGracePeriodDays();
    }

    @Override
    @Transactional(readOnly = true)
    public int repeatFailureThreshold() {
        return current().repeatFailureThreshold();
    }

    @Override
    @Transactional(readOnly = true)
    public int repeatFailureWindowDays() {
        return current().repeatFailureWindowDays();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean meterBasedOperatingTime() {
        return current().meterBasedOperatingTime();
    }

    @Override
    @Transactional(readOnly = true)
    public RecommendationThresholds recommendationThresholds() {
        SettingsValues.RecommendationThresholds thresholds = current().recommendations();
        return new RecommendationThresholds(thresholds.pmOverdueDays(), thresholds.comparisonWindowDays(),
                thresholds.mtbfDeclinePercent(), thresholds.mttrIncreasePercent(), thresholds.minEventsPerWindow(),
                thresholds.repeatedCorrectiveCount(), thresholds.repeatedCorrectiveDays(),
                thresholds.monthlyDowntimeCostThreshold());
    }

    /** An organization created before settings existed uses the default settings. */
    private SettingsValues current() {
        return settings.findCurrent()
                .map(found -> found.values())
                .orElseGet(() -> SettingsValues.defaults("UTC", "USD"));
    }
}
