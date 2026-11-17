package com.workix.organization.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * A place in the factory: a site, an area of a site, or a production line in an area (FR-02). The type and the
 * parent are fixed when the location is created. Never deleted: deactivated instead.
 * <p>
 * The parent is loaded with the location (the hierarchy is at most three levels deep), so the full path is always
 * available.
 */
@Entity
@Table(name = "location")
public class Location extends OrganizationOwnedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private LocationType type;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "parent_id", updatable = false)
    private Location parent;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected Location() {
    }

    /** The caller has checked that {@code parent} fits {@code type} (see {@link LocationType#parentType()}). */
    public Location(LocationType type, Location parent, String name, String description) {
        this.type = Objects.requireNonNull(type, "type");
        this.parent = parent;
        describe(name, description);
    }

    public void describe(String name, String description) {
        this.name = Objects.requireNonNull(name, "name").trim();
        this.description = FactoryDetails.blankToNull(description);
    }

    public void deactivate() {
        active = false;
    }

    public void activate() {
        active = true;
    }

    /** For example {@code "Main plant / Packaging / Line 2"}. */
    public String path() {
        Deque<String> names = new ArrayDeque<>();
        for (Location location = this; location != null; location = location.parent) {
            names.addFirst(location.name);
        }
        return String.join(" / ", names);
    }

    public LocationType getType() {
        return type;
    }

    public Location getParent() {
        return parent;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isActive() {
        return active;
    }
}
