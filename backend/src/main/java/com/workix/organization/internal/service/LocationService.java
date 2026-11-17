package com.workix.organization.internal.service;

import com.workix.organization.OrganizationErrorCode;
import com.workix.organization.internal.domain.Location;
import com.workix.organization.internal.domain.LocationRepository;
import com.workix.organization.internal.domain.LocationType;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The location hierarchy: site, then area, then production line (FR-02, US-03.2). Names are unique among a
 * location's siblings. Locations are deactivated, never deleted, and only from the bottom up.
 */
@Service
public class LocationService {

    private final LocationRepository locations;

    LocationService(LocationRepository locations) {
        this.locations = locations;
    }

    /** Filters for the location list; {@code null} means "any". */
    public record LocationFilter(String query, LocationType type, UUID parentId, Boolean active) {
    }

    /** One location with its children, for the hierarchy view. */
    public record Node(Location location, List<Node> children) {
    }

    @Transactional(readOnly = true)
    public Page<Location> list(LocationFilter filter, Pageable pageable) {
        return locations.findAll(matching(filter), pageable);
    }

    /** Every location of the organization as a tree of sites, sorted by name on each level. */
    @Transactional(readOnly = true)
    public List<Node> tree() {
        Map<UUID, Node> nodes = new LinkedHashMap<>();
        List<Location> all = locations.findAll(Sort.by("name"));
        all.forEach(location -> nodes.put(location.getId(), new Node(location, new ArrayList<>())));
        List<Node> sites = new ArrayList<>();
        for (Location location : all) {
            Node node = nodes.get(location.getId());
            if (location.getParent() == null) {
                sites.add(node);
            } else {
                nodes.get(location.getParent().getId()).children().add(node);
            }
        }
        return sites;
    }

    @Transactional(readOnly = true)
    public Location get(UUID id) {
        return load(id);
    }

    @Transactional
    public Location create(LocationType type, UUID parentId, String name, String description) {
        Location parent = parentFor(type, parentId);
        requireNameFree(parent, name.trim(), null);
        return locations.saveAndFlush(new Location(type, parent, name, description));
    }

    @Transactional
    public Location update(UUID id, long version, String name, String description) {
        Location location = load(id);
        location.checkVersion(version);
        requireNameFree(location.getParent(), name.trim(), id);
        location.describe(name, description);
        return locations.saveAndFlush(location);
    }

    @Transactional
    public Location deactivate(UUID id) {
        Location location = load(id);
        if (locations.existsByParentAndActiveTrue(location)) {
            throw new BusinessRuleException(OrganizationErrorCode.LOCATION_HAS_ACTIVE_CHILDREN,
                    "Deactivate the locations inside '" + location.getName() + "' first.");
        }
        location.deactivate();
        return locations.saveAndFlush(location);
    }

    @Transactional
    public Location activate(UUID id) {
        Location location = load(id);
        requireActive(location.getParent());
        location.activate();
        return locations.saveAndFlush(location);
    }

    private Location load(UUID id) {
        return locations.findById(id).orElseThrow(() -> NotFoundException.of("Location", id));
    }

    /** The parent a new location of {@code type} goes under; checks it fits the hierarchy and is active. */
    private Location parentFor(LocationType type, UUID parentId) {
        LocationType parentType = type.parentType();
        if (parentType == null) {
            if (parentId != null) {
                throw invalidParent("A site cannot be placed inside another location.");
            }
            return null;
        }
        if (parentId == null) {
            throw invalidParent("Choose the " + label(parentType) + " this " + label(type) + " belongs to.");
        }
        // Another organization's location is simply not found, which gives the same answer as a wrong id.
        Location parent = locations.findById(parentId)
                .orElseThrow(() -> invalidParent("The parent location was not found."));
        if (parent.getType() != parentType) {
            throw invalidParent("A " + label(type) + " must be placed inside a " + label(parentType) + ".");
        }
        requireActive(parent);
        return parent;
    }

    private static void requireActive(Location parent) {
        if (parent != null && !parent.isActive()) {
            throw new BusinessRuleException(OrganizationErrorCode.LOCATION_PARENT_INACTIVE,
                    "'" + parent.getName() + "' is deactivated. Activate it first.");
        }
    }

    private void requireNameFree(Location parent, String name, UUID exceptId) {
        boolean taken;
        if (parent == null) {
            taken = exceptId == null
                    ? locations.existsByParentIsNullAndNameIgnoreCase(name)
                    : locations.existsByParentIsNullAndNameIgnoreCaseAndIdNot(name, exceptId);
        } else {
            taken = exceptId == null
                    ? locations.existsByParentAndNameIgnoreCase(parent, name)
                    : locations.existsByParentAndNameIgnoreCaseAndIdNot(parent, name, exceptId);
        }
        if (taken) {
            throw new ConflictException(OrganizationErrorCode.LOCATION_NAME_TAKEN, parent == null
                    ? "A site named '" + name + "' already exists."
                    : "'" + parent.getName() + "' already contains a location named '" + name + "'.");
        }
    }

    private static BusinessRuleException invalidParent(String message) {
        return new BusinessRuleException(OrganizationErrorCode.INVALID_LOCATION_PARENT, message);
    }

    private static String label(LocationType type) {
        return switch (type) {
            case SITE -> "site";
            case AREA -> "area";
            case PRODUCTION_LINE -> "production line";
        };
    }

    private static Specification<Location> matching(LocationFilter filter) {
        Specification<Location> spec = Specification.unrestricted();
        if (filter.query() != null && !filter.query().isBlank()) {
            String pattern = "%" + Like.escape(filter.query().trim().toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, query, cb) -> cb.like(cb.lower(root.get("name")), pattern, Like.ESCAPE));
        }
        if (filter.type() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("type"), filter.type()));
        }
        if (filter.parentId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("parent").get("id"), filter.parentId()));
        }
        if (filter.active() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("active"), filter.active()));
        }
        return spec;
    }
}
