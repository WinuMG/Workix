package com.workix.organization;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.OrganizationAccessSetup;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.internal.domain.Department;
import com.workix.organization.internal.domain.DepartmentRepository;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.organization.internal.service.EmployeeService;
import com.workix.organization.internal.service.OrganizationProfileService;
import com.workix.organization.internal.service.TeamService;
import com.workix.shared.error.StaleVersionException;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;

/**
 * Module test of organization (sub-task 01.3.4): the module starts on its own (identity is replaced by mocks of its
 * public interfaces) and publishes {@link OrganizationSettingsChanged} with only the settings that changed, and
 * nothing when nothing changed or the change is refused. The detailed rules are in {@code OrganizationSettingsIT}.
 * Changes to teams, their members and the department of an employee (US-03.3) are announced as well; their rules are
 * in {@code TeamsIT}.
 */
@WorkixModuleTest
@RecordApplicationEvents
class OrganizationModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    OrganizationAccessSetup accessSetup;

    @MockitoBean
    UserDirectory users;

    @Autowired
    TeamService teams;

    @Autowired
    EmployeeService employees;

    @Autowired
    DepartmentRepository departments;

    @Autowired
    JdbcTemplate jdbc;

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

    @Test
    void teamAndMemberChangesArePublished(ApplicationEvents events) {
        employeeExists();

        TenantContext.runAs(organization, () -> {
            UUID team = teams.create("Press team", null).team().getId();
            teams.addMember(team, administrator);
            teams.removeMember(team, administrator);
            teams.deactivate(team);
            // Already deactivated: nothing changes, so nothing is announced.
            teams.deactivate(team);
        });

        assertThat(events.stream(MaintenanceTeamChanged.class).map(MaintenanceTeamChanged::change))
                .containsExactly(MaintenanceTeamChanged.Change.CREATED, MaintenanceTeamChanged.Change.DEACTIVATED);
        assertThat(events.stream(TeamMembershipChanged.class)).hasSize(2)
                .allSatisfy(event -> {
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.teamName()).isEqualTo("Press team");
                    assertThat(event.userId()).isEqualTo(administrator);
                })
                .extracting(TeamMembershipChanged::joined).containsExactly(true, false);
    }

    @Test
    void movingAnEmployeeToAnotherDepartmentIsPublishedOnce(ApplicationEvents events) {
        employeeExists();

        TenantContext.runAs(organization, () -> {
            UUID press = departments.save(new Department("Press shop", null, null, null)).getId();
            UUID paint = departments.save(new Department("Paint shop", null, null, null)).getId();
            employees.assignDepartment(administrator, press);
            employees.assignDepartment(administrator, press);
            employees.assignDepartment(administrator, paint);
            employees.assignDepartment(administrator, null);
        });

        assertThat(events.stream(EmployeeDepartmentChanged.class))
                .extracting(event -> event.previousDepartment() + " > " + event.department())
                .containsExactly("null > Press shop", "Press shop > Paint shop", "Paint shop > null");
    }

    /** The user the identity module would know; its row exists because memberships refer to it. */
    private void employeeExists() {
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, version, organization_id, email, password_hash,
                    full_name) values (?, now(), now(), 0, ?, ?, 'x', 'Tess Technician')""",
                administrator, organization, administrator + "@example.com");
        given(users.findUsers(anyCollection())).willReturn(Map.of(administrator, new UserSummary(administrator,
                "Tess Technician", administrator + "@example.com", true, Set.of())));
    }

    private SettingsValues withLeadTime(int days) {
        SettingsValues d = defaults;
        return new SettingsValues(d.timeZone(), d.currency(), d.workingHours(), d.priorityWeights(),
                d.repeatFailureThreshold(), d.repeatFailureWindowDays(), d.defaultDowntimeCostPerHour(),
                d.laborRatePerHour(), days, d.pmGracePeriodDays(), d.recommendations(), d.meterBasedOperatingTime());
    }
}
