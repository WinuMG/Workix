package com.workix.organization.internal.service;

import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;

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

    /** An organization created before settings existed uses the default settings. */
    private SettingsValues current() {
        return settings.findCurrent()
                .map(found -> found.values())
                .orElseGet(() -> SettingsValues.defaults("UTC", "USD"));
    }
}
