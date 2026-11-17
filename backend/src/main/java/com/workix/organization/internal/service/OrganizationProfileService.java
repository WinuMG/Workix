package com.workix.organization.internal.service;

import com.workix.organization.OrganizationSettingsChanged;
import com.workix.organization.internal.domain.FactoryDetails;
import com.workix.organization.internal.domain.Organization;
import com.workix.organization.internal.domain.OrganizationRepository;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.identity.CurrentUserProvider;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The logged-in user's own organization: its factory details and its settings (FR-01, US-03.2). There is no id to
 * ask for: the organization always comes from the access token.
 */
@Service
public class OrganizationProfileService {

    private final OrganizationRepository organizations;
    private final OrganizationSettingsRepository settings;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;

    OrganizationProfileService(OrganizationRepository organizations, OrganizationSettingsRepository settings,
            CurrentUserProvider currentUser, ApplicationEventPublisher events) {
        this.organizations = organizations;
        this.settings = settings;
        this.currentUser = currentUser;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Organization getOrganization() {
        return loadOrganization();
    }

    @Transactional
    public Organization updateOrganization(long version, FactoryDetails details) {
        Organization organization = loadOrganization();
        organization.checkVersion(version);
        organization.changeDetails(details);
        return organizations.saveAndFlush(organization);
    }

    @Transactional(readOnly = true)
    public OrganizationSettings getSettings() {
        return loadSettings();
    }

    /** Replaces every setting and announces which ones changed. */
    @Transactional
    public OrganizationSettings updateSettings(long version, SettingsValues values) {
        OrganizationSettings current = loadSettings();
        current.checkVersion(version);
        Map<String, String> before = current.values().asMap();
        current.apply(values);
        OrganizationSettings saved = settings.saveAndFlush(current);

        Map<String, String> after = saved.values().asMap();
        Map<String, String> previousValues = new LinkedHashMap<>();
        Map<String, String> newValues = new LinkedHashMap<>();
        after.forEach((name, value) -> {
            if (!value.equals(before.get(name))) {
                previousValues.put(name, before.get(name));
                newValues.put(name, value);
            }
        });
        if (!newValues.isEmpty()) {
            events.publishEvent(new OrganizationSettingsChanged(UUID.randomUUID(), saved.getOrganizationId(),
                    currentUser.require().userId(), previousValues, newValues));
        }
        return saved;
    }

    private Organization loadOrganization() {
        return organizations.findCurrent()
                .orElseThrow(() -> NotFoundException.of("Organization", currentUser.require().organizationId()));
    }

    private OrganizationSettings loadSettings() {
        return settings.findCurrent()
                .orElseThrow(() -> NotFoundException.of("Organization settings", currentUser.require().organizationId()));
    }
}
