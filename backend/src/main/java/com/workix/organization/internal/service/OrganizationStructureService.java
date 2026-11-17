package com.workix.organization.internal.service;

import com.workix.organization.OrganizationStructure;
import com.workix.organization.internal.domain.Department;
import com.workix.organization.internal.domain.DepartmentRepository;
import com.workix.organization.internal.domain.Location;
import com.workix.organization.internal.domain.LocationRepository;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class OrganizationStructureService implements OrganizationStructure {

    private final DepartmentRepository departments;
    private final LocationRepository locations;
    private final OrganizationSettingsRepository settings;

    OrganizationStructureService(DepartmentRepository departments, LocationRepository locations,
            OrganizationSettingsRepository settings) {
        this.departments = departments;
        this.locations = locations;
        this.settings = settings;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DepartmentView> findDepartment(UUID id) {
        return id == null ? Optional.empty() : departments.findById(id).map(OrganizationStructureService::view);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, DepartmentView> findDepartments(Collection<UUID> ids) {
        return departments.findAllById(new HashSet<>(ids)).stream()
                .map(OrganizationStructureService::view)
                .collect(Collectors.toMap(DepartmentView::id, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<DepartmentView> activeDepartments() {
        return departments.findAll(Sort.by("name")).stream()
                .filter(Department::isActive)
                .map(OrganizationStructureService::view)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocationView> findLocation(UUID id) {
        return id == null ? Optional.empty() : locations.findById(id).map(OrganizationStructureService::view);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, LocationView> findLocations(Collection<UUID> ids) {
        return locations.findAllById(new HashSet<>(ids)).stream()
                .map(OrganizationStructureService::view)
                .collect(Collectors.toMap(LocationView::id, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<LocationView> activeLocations() {
        return locations.findAll().stream()
                .filter(Location::isActive)
                .sorted(Comparator.comparing((Location location) -> location.getType().ordinal())
                        .thenComparing(Location::path))
                .map(OrganizationStructureService::view)
                .toList();
    }

    /** Organizations have a few hundred locations at most, so walking all of them in memory is cheap. */
    @Override
    @Transactional(readOnly = true)
    public Set<UUID> locationWithDescendants(UUID id) {
        List<Location> all = locations.findAll();
        Set<UUID> found = new LinkedHashSet<>();
        if (all.stream().noneMatch(location -> location.getId().equals(id))) {
            return found;
        }
        Deque<UUID> pending = new ArrayDeque<>(List.of(id));
        while (!pending.isEmpty()) {
            UUID current = pending.pop();
            if (found.add(current)) {
                all.stream()
                        .filter(location -> location.getParent() != null
                                && location.getParent().getId().equals(current))
                        .forEach(location -> pending.push(location.getId()));
            }
        }
        return found;
    }

    /** An organization that has no settings yet (created before settings existed) uses the default settings. */
    @Override
    @Transactional(readOnly = true)
    public BigDecimal defaultDowntimeCostPerHour() {
        return settings.findCurrent()
                .map(current -> current.values().defaultDowntimeCostPerHour())
                .orElseGet(() -> SettingsValues.defaults("UTC", "USD").defaultDowntimeCostPerHour());
    }

    private static DepartmentView view(Department department) {
        return new DepartmentView(department.getId(), department.getName(), department.getCode(),
                department.getDowntimeCostPerHour(), department.isActive());
    }

    private static LocationView view(Location location) {
        return new LocationView(location.getId(), location.getType().name(), location.getName(), location.path(),
                location.isActive());
    }
}
