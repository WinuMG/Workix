package com.workix.organization.internal.bootstrap;

import com.workix.organization.internal.domain.Department;
import com.workix.organization.internal.domain.DepartmentRepository;
import com.workix.organization.internal.domain.FactoryDetails;
import com.workix.organization.internal.domain.Location;
import com.workix.organization.internal.domain.LocationRepository;
import com.workix.organization.internal.domain.LocationType;
import com.workix.organization.internal.domain.MaintenanceTeam;
import com.workix.organization.internal.domain.MaintenanceTeamRepository;
import com.workix.organization.internal.domain.Organization;
import com.workix.organization.internal.domain.OrganizationRepository;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.shared.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Local development only ({@code local} profile): gives the demo organization (the one the identity module's demo
 * users belong to) its factory details, default settings, two departments, two maintenance teams and a small location tree, when it has
 * none yet. Runs before the equipment demo data, which is placed in them.
 */
@Component
@Profile("local")
@Order(10)
class LocalDemoOrganization implements ApplicationRunner {

    private final OrganizationRepository organizations;
    private final OrganizationSettingsRepository settings;
    private final DepartmentRepository departments;
    private final LocationRepository locations;
    private final MaintenanceTeamRepository teams;
    private final TransactionTemplate tx;
    private final UUID organizationId;

    LocalDemoOrganization(OrganizationRepository organizations, OrganizationSettingsRepository settings,
            DepartmentRepository departments, LocationRepository locations, MaintenanceTeamRepository teams,
            TransactionTemplate tx, @Value("${workix.identity.demo.organization-id}") UUID organizationId) {
        this.organizations = organizations;
        this.settings = settings;
        this.departments = departments;
        this.locations = locations;
        this.teams = teams;
        this.tx = tx;
        this.organizationId = organizationId;
    }

    @Override
    public void run(ApplicationArguments args) {
        TenantContext.runAs(organizationId, () -> tx.executeWithoutResult(status -> {
            if (organizations.findCurrent().isEmpty()) {
                organizations.save(new Organization(
                        new FactoryDetails("Demo Factory", null, null, null, null, null)));
            }
            if (settings.findCurrent().isEmpty()) {
                settings.save(new OrganizationSettings(SettingsValues.defaults("UTC", "USD")));
            }
            department("Production", "PRD", "Presses, assembly and packaging lines", new BigDecimal("2500.00"));
            department("Utilities", "UTL", "Compressed air, water and power", null);
            team("Mechanical team", "Presses, conveyors and hydraulics");
            team("Electrical team", "Drives, controls and power");
            if (!locations.existsByParentIsNullAndNameIgnoreCase("Main plant")) {
                Location plant = locations.save(new Location(LocationType.SITE, null, "Main plant", null));
                Location pressShop = locations.save(new Location(LocationType.AREA, plant, "Press shop", null));
                locations.save(new Location(LocationType.PRODUCTION_LINE, pressShop, "Press line 1", null));
                Location assembly = locations.save(new Location(LocationType.AREA, plant, "Assembly", null));
                locations.save(new Location(LocationType.PRODUCTION_LINE, assembly, "Assembly line 1", null));
                locations.save(new Location(LocationType.AREA, plant, "Utility room", null));
            }
        }));
    }

    private void team(String name, String description) {
        if (!teams.existsByNameIgnoreCase(name)) {
            teams.save(new MaintenanceTeam(name, description));
        }
    }

    private void department(String name, String code, String description, BigDecimal downtimeCostPerHour) {
        if (!departments.existsByNameIgnoreCase(name) && !departments.existsByCode(code)) {
            departments.save(new Department(name, code, description, downtimeCostPerHour));
        }
    }
}
