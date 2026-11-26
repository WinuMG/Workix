package com.workix.organization;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.OrganizationAccessSetup;
import com.workix.identity.Permission;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.organization.internal.service.OrganizationProfileService;
import com.workix.shared.error.StaleVersionException;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * Module test of organization (sub-task 01.3.4): the module starts on its own (identity is replaced by mocks of its
 * public interfaces) and publishes {@link OrganizationSettingsChanged} with only the settings that changed, and
 * nothing when nothing changed or the change is refused. The detailed rules are in {@code OrganizationSettingsIT}.
 */
@WorkixModuleTest
@RecordApplicationEvents
class OrganizationModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    OrganizationAccessSetup accessSetup;

    @Autowired
    OrganizationProfileService profiles;

    @Autowired
    OrganizationSettingsRepository settings;

    UUID organization;
    UUID administrator;
    final SettingsValues defaults = SettingsValues.defaults("Asia/Colombo", "LKR");
    long version;

    @BeforeEach
    void createSettings() {
        organization = UUID.randomUUID();
        administrator = UUID.randomUUID();
        CurrentUser user = new CurrentUser(administrator, organization, "admin@example.com",
                EnumSet.allOf(Permission.class));
        given(currentUser.require()).willReturn(user);
        given(currentUser.current()).willReturn(Optional.of(user));
        version = TenantContext.callAs(organization, () -> settings.save(new OrganizationSettings(defaults)))
                .getVersion();
    }

    @Test
    void changingSettingsPublishesOnlyTheChangedValues(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> profiles.updateSettings(version, withLeadTime(14)));
                })
                .andWaitForEventOfType(OrganizationSettingsChanged.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.changedBy()).isEqualTo(administrator);
                    assertThat(event.previousValues()).containsExactlyEntriesOf(Map.of("pmLeadTimeDays", "7"));
                    assertThat(event.newValues()).containsExactlyEntriesOf(Map.of("pmLeadTimeDays", "14"));
                });
    }

    @Test
    void savingUnchangedSettingsPublishesNothing(ApplicationEvents events) {
        TenantContext.runAs(organization, () -> profiles.updateSettings(version, defaults));

        assertThat(events.stream(OrganizationSettingsChanged.class)).isEmpty();
    }

    @Test
    void refusedChangePublishesNothing(ApplicationEvents events) {
        assertThatThrownBy(() -> TenantContext.runAs(organization,
                () -> profiles.updateSettings(version + 1, withLeadTime(14))))
                .isInstanceOf(StaleVersionException.class);

        assertThat(events.stream(OrganizationSettingsChanged.class)).isEmpty();
    }

    private SettingsValues withLeadTime(int days) {
        SettingsValues d = defaults;
        return new SettingsValues(d.timeZone(), d.currency(), d.workingHours(), d.priorityWeights(),
                d.repeatFailureThreshold(), d.repeatFailureWindowDays(), d.defaultDowntimeCostPerHour(),
                d.laborRatePerHour(), days, d.pmGracePeriodDays(), d.recommendations(), d.meterBasedOperatingTime());
    }
}
