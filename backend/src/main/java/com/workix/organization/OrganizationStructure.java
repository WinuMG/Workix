package com.workix.organization;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Read access to the current organization's departments, locations and default downtime cost for other modules
 * (specification 8.2: a module never reads another module's tables). Everything is scoped to the current
 * organization, so another organization's ids are simply not found.
 */
public interface OrganizationStructure {

    Optional<DepartmentView> findDepartment(UUID id);

    /** The departments with these ids; ids that are not found are left out. */
    Map<UUID, DepartmentView> findDepartments(Collection<UUID> ids);

    /** Active departments, by name. */
    List<DepartmentView> activeDepartments();

    Optional<LocationView> findLocation(UUID id);

    /** The locations with these ids; ids that are not found are left out. */
    Map<UUID, LocationView> findLocations(Collection<UUID> ids);

    /** Active locations, sites first, then areas, then production lines. */
    List<LocationView> activeLocations();

    /** The location and every location inside it (its areas and their production lines); empty if not found. */
    Set<UUID> locationWithDescendants(UUID id);

    /** Used for equipment whose department has no rate of its own (FR-02). */
    BigDecimal defaultDowntimeCostPerHour();

    /** @param downtimeCostPerHour empty means the organization default applies */
    record DepartmentView(UUID id, String name, String code, BigDecimal downtimeCostPerHour, boolean active) {
    }

    /**
     * @param type SITE, AREA or PRODUCTION_LINE
     * @param path for example {@code "Main plant / Packaging / Line 2"}
     */
    record LocationView(UUID id, String type, String name, String path, boolean active) {
    }
}
