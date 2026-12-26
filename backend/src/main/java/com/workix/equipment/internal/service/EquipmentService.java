package com.workix.equipment.internal.service;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCriticalityChanged;
import com.workix.equipment.EquipmentDowntimeCost;
import com.workix.equipment.EquipmentErrorCode;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentCategory;
import com.workix.equipment.internal.domain.EquipmentCategoryRepository;
import com.workix.equipment.internal.domain.EquipmentDetails;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.equipment.internal.domain.MeterReading;
import com.workix.equipment.internal.domain.MeterReadingRepository;
import com.workix.equipment.internal.domain.Text;
import com.workix.identity.CurrentUserProvider;
import com.workix.organization.OrganizationStructure;
import com.workix.organization.OrganizationStructure.DepartmentView;
import com.workix.organization.OrganizationStructure.LocationView;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The equipment registry (US-04.1, FR-02): register, edit, search and retire equipment, and work out the downtime
 * cost per hour that applies to each piece.
 */
@Service
public class EquipmentService implements EquipmentDowntimeCost {

    static final String ASSET_CODE_CONSTRAINT = "uk_equipment_organization_asset_code";

    private final EquipmentRepository equipment;
    private final EquipmentCategoryRepository categories;
    private final MeterReadingRepository meterReadings;
    private final OrganizationStructure structure;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    EquipmentService(EquipmentRepository equipment, EquipmentCategoryRepository categories,
            MeterReadingRepository meterReadings, OrganizationStructure structure, CurrentUserProvider currentUser,
            ApplicationEventPublisher events, Clock clock) {
        this.equipment = equipment;
        this.categories = categories;
        this.meterReadings = meterReadings;
        this.structure = structure;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /**
     * What a user typed in for a piece of equipment; ids are checked against the organization before use.
     *
     * @param initialMeterReading only used when the equipment is registered, as its first reading; later ones are
     *                            recorded with {@link MeterReadingService}
     */
    public record EquipmentInput(String assetCode, String name, String description, UUID categoryId,
            String manufacturer, String modelNumber, String serialNumber, UUID departmentId, UUID locationId,
            LocalDate purchaseDate, LocalDate installationDate, LocalDate warrantyExpiry, Criticality criticality,
            BigDecimal downtimeCostPerHour, BigDecimal initialMeterReading) {
    }

    /**
     * Filters for the equipment list; {@code null} or empty means "any".
     *
     * @param locationId also matches equipment in the locations inside it (a site finds its areas' lines)
     */
    public record EquipmentFilter(String query, UUID categoryId, UUID departmentId, UUID locationId,
            Set<EquipmentStatus> statuses, Set<Criticality> criticalities) {
    }

    /** A piece of equipment with the names of what it refers to and the downtime cost that applies to it. */
    public record EquipmentView(Equipment equipment, DepartmentView department, LocationView location,
            DowntimeCost downtimeCost) {
    }

    /** @param byStatus every status, with zero for statuses no equipment has */
    public record Summary(long total, Map<EquipmentStatus, Long> byStatus, long criticalInService) {
    }

    @Transactional(readOnly = true)
    public Page<EquipmentView> list(EquipmentFilter filter, Pageable pageable) {
        Page<Equipment> page = equipment.findAll(matching(filter), pageable);
        List<Equipment> content = page.getContent();
        Map<UUID, DepartmentView> departments = structure.findDepartments(
                content.stream().map(Equipment::getDepartmentId).filter(Objects::nonNull).toList());
        Map<UUID, LocationView> locations = structure.findLocations(
                content.stream().map(Equipment::getLocationId).filter(Objects::nonNull).toList());
        BigDecimal organizationRate = structure.defaultDowntimeCostPerHour();
        return page.map(item -> view(item, departments.get(item.getDepartmentId()),
                locations.get(item.getLocationId()), organizationRate));
    }

    @Transactional(readOnly = true)
    public EquipmentView get(UUID id) {
        return view(load(id));
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        Map<EquipmentStatus, Long> byStatus = new EnumMap<>(EquipmentStatus.class);
        for (EquipmentStatus status : EquipmentStatus.values()) {
            byStatus.put(status, 0L);
        }
        equipment.countByStatus().forEach(count -> byStatus.put(count.getStatus(), count.getCount()));
        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();
        return new Summary(total, byStatus, equipment.countCriticalInService());
    }

    @Transactional
    public EquipmentView create(EquipmentInput input) {
        EquipmentDetails details = details(input, null);
        requireAssetCodeFree(details.assetCode(), null);
        Equipment saved = save(new Equipment(details, input.initialMeterReading()));
        if (input.initialMeterReading() != null) {
            meterReadings.save(MeterReading.first(saved.getId(), clock.instant().truncatedTo(ChronoUnit.MICROS),
                    input.initialMeterReading(), MeterReadingService.INITIAL_NOTE, currentUser.require().userId()));
        }
        return view(saved);
    }

    /**
     * A changed criticality publishes {@link EquipmentCriticalityChanged}, so the priorities of the equipment's
     * unfinished work orders are recalculated.
     *
     * @throws com.workix.shared.error.StaleVersionException when {@code version} is not the current one
     */
    @Transactional
    public EquipmentView update(UUID id, long version, EquipmentInput input) {
        Equipment existing = load(id);
        existing.checkVersion(version);
        EquipmentDetails details = details(input, existing);
        requireAssetCodeFree(details.assetCode(), id);
        Criticality previousCriticality = existing.getCriticality();
        existing.change(details);
        Equipment saved = save(existing);
        if (saved.getCriticality() != previousCriticality) {
            events.publishEvent(new EquipmentCriticalityChanged(UUID.randomUUID(), saved.getOrganizationId(),
                    saved.getId(), saved.getAssetCode(), previousCriticality, saved.getCriticality(),
                    currentUser.require().userId()));
        }
        return view(saved);
    }

    /** Retired equipment keeps its history, becomes read-only and gets no new work orders or schedules. */
    @Transactional
    public EquipmentView retire(UUID id, long version, String reason) {
        Equipment existing = load(id);
        existing.checkVersion(version);
        EquipmentStatus previous = existing.getStatus();
        existing.retire(reason, clock.instant());
        Equipment saved = save(existing);
        events.publishEvent(new EquipmentStatusChanged(UUID.randomUUID(), saved.getOrganizationId(), saved.getId(),
                saved.getAssetCode(), previous, EquipmentStatus.RETIRED, currentUser.require().userId(),
                saved.getRetirementReason()));
        return view(saved);
    }

    /**
     * Sets the status by hand (US-04.4, sub-task 04.4.2). Only for users with {@code EQUIPMENT_MANAGE} (checked on
     * the endpoint); like every status change it publishes {@link EquipmentStatusChanged}, which the audit trail
     * records with who did it and why.
     */
    @Transactional
    public EquipmentView changeStatus(UUID id, long version, EquipmentStatus target, String reason) {
        Equipment existing = load(id);
        existing.checkVersion(version);
        EquipmentStatus previous = existing.getStatus();
        existing.changeStatus(target);
        Equipment saved = save(existing);
        events.publishEvent(new EquipmentStatusChanged(UUID.randomUUID(), saved.getOrganizationId(), saved.getId(),
                saved.getAssetCode(), previous, saved.getStatus(), currentUser.require().userId(),
                Text.blankToNull(reason)));
        return view(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public DowntimeCost of(UUID equipmentId) {
        return get(equipmentId).downtimeCost();
    }

    private Equipment load(UUID id) {
        return equipment.findById(id).orElseThrow(() -> NotFoundException.of("Equipment", id));
    }

    private EquipmentView view(Equipment item) {
        return view(item, structure.findDepartment(item.getDepartmentId()).orElse(null),
                structure.findLocation(item.getLocationId()).orElse(null), structure.defaultDowntimeCostPerHour());
    }

    private static EquipmentView view(Equipment item, DepartmentView department, LocationView location,
            BigDecimal organizationRate) {
        DowntimeCost cost = DowntimeCostRule.resolve(item.getDowntimeCostPerHour(),
                department == null ? null : department.downtimeCostPerHour(), organizationRate);
        return new EquipmentView(item, department, location, cost);
    }

    private Equipment save(Equipment item) {
        try {
            return equipment.saveAndFlush(item);
        } catch (DataIntegrityViolationException e) {
            if (Constraints.violates(e, ASSET_CODE_CONSTRAINT)) {
                throw assetCodeTaken(item.getAssetCode());
            }
            throw e;
        }
    }

    /**
     * Checks the references and dates. A category, department or location that was deactivated after the equipment
     * was assigned to it stays allowed; only choosing a deactivated one is rejected.
     */
    private EquipmentDetails details(EquipmentInput input, Equipment existing) {
        if (input.purchaseDate() != null && input.installationDate() != null
                && input.installationDate().isBefore(input.purchaseDate())) {
            throw new BusinessRuleException(EquipmentErrorCode.INSTALLED_BEFORE_PURCHASE,
                    "The installation date cannot be before the purchase date.");
        }
        EquipmentCategory category = null;
        if (input.categoryId() != null) {
            category = categories.findById(input.categoryId()).orElseThrow(() -> new BusinessRuleException(
                    EquipmentErrorCode.UNKNOWN_CATEGORY, "Equipment category " + input.categoryId() + " was not found."));
            boolean unchanged = existing != null && existing.getCategory() != null
                    && existing.getCategory().getId().equals(category.getId());
            if (!category.isActive() && !unchanged) {
                throw new BusinessRuleException(EquipmentErrorCode.CATEGORY_INACTIVE,
                        "The category '" + category.getName() + "' is deactivated.");
            }
        }
        if (input.departmentId() != null) {
            DepartmentView department = structure.findDepartment(input.departmentId())
                    .orElseThrow(() -> new BusinessRuleException(EquipmentErrorCode.UNKNOWN_DEPARTMENT,
                            "Department " + input.departmentId() + " was not found."));
            boolean unchanged = existing != null && department.id().equals(existing.getDepartmentId());
            if (!department.active() && !unchanged) {
                throw new BusinessRuleException(EquipmentErrorCode.DEPARTMENT_INACTIVE,
                        "The department '" + department.name() + "' is deactivated.");
            }
        }
        if (input.locationId() != null) {
            LocationView location = structure.findLocation(input.locationId())
                    .orElseThrow(() -> new BusinessRuleException(EquipmentErrorCode.UNKNOWN_LOCATION,
                            "Location " + input.locationId() + " was not found."));
            boolean unchanged = existing != null && location.id().equals(existing.getLocationId());
            if (!location.active() && !unchanged) {
                throw new BusinessRuleException(EquipmentErrorCode.LOCATION_INACTIVE,
                        "The location '" + location.path() + "' is deactivated.");
            }
        }
        return new EquipmentDetails(input.assetCode(), input.name(), input.description(), category,
                input.manufacturer(), input.modelNumber(), input.serialNumber(), input.departmentId(),
                input.locationId(), input.purchaseDate(), input.installationDate(), input.warrantyExpiry(),
                input.criticality(), input.downtimeCostPerHour());
    }

    private void requireAssetCodeFree(String assetCode, UUID exceptId) {
        boolean taken = exceptId == null
                ? equipment.existsByAssetCode(assetCode)
                : equipment.existsByAssetCodeAndIdNot(assetCode, exceptId);
        if (taken) {
            throw assetCodeTaken(assetCode);
        }
    }

    private static ConflictException assetCodeTaken(String assetCode) {
        return new ConflictException(EquipmentErrorCode.ASSET_CODE_TAKEN,
                "Equipment with asset code '" + assetCode + "' already exists.");
    }

    private Specification<Equipment> matching(EquipmentFilter filter) {
        Specification<Equipment> spec = Specification.unrestricted();
        String query = Text.blankToNull(filter.query());
        if (query != null) {
            String pattern = "%" + Like.escape(query.toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, q, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("assetCode")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("serialNumber")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("manufacturer")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("modelNumber")), pattern, Like.ESCAPE)));
        }
        if (filter.categoryId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("category").get("id"), filter.categoryId()));
        }
        if (filter.departmentId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("departmentId"), filter.departmentId()));
        }
        if (filter.locationId() != null) {
            Set<UUID> locations = structure.locationWithDescendants(filter.locationId());
            spec = spec.and((root, q, cb) -> locations.isEmpty()
                    ? cb.disjunction()
                    : root.get("locationId").in(locations));
        }
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            spec = spec.and((root, q, cb) -> root.get("status").in(filter.statuses()));
        }
        if (filter.criticalities() != null && !filter.criticalities().isEmpty()) {
            spec = spec.and((root, q, cb) -> root.get("criticality").in(filter.criticalities()));
        }
        return spec;
    }
}
