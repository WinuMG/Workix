package com.workix.equipment.internal.domain;

import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;

/**
 * A kind of equipment, for example "Hydraulic press" or "Conveyor" (FR-02). Each organization keeps its own list.
 * Never deleted, because equipment refers to it: deactivated instead (US-04.4).
 */
@Entity
@Table(name = "equipment_category")
public class EquipmentCategory extends OrganizationOwnedEntity {

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected EquipmentCategory() {
    }

    public EquipmentCategory(String name, String description) {
        this.name = Objects.requireNonNull(name, "name").trim();
        this.description = Text.blankToNull(description);
    }

    /** Renames it or changes its description; equipment already in it keeps it. */
    public void change(String name, String description) {
        this.name = Objects.requireNonNull(name, "name").trim();
        this.description = Text.blankToNull(description);
    }

    /**
     * New equipment can no longer be put in it. Equipment already in it keeps it, and it stays visible in lists
     * and history.
     *
     * @throws InvalidStateTransitionException when it is already deactivated
     */
    public void deactivate() {
        if (!active) {
            throw new InvalidStateTransitionException("equipment category", "INACTIVE", "deactivate");
        }
        active = false;
    }

    /** @throws InvalidStateTransitionException when it is already active */
    public void activate() {
        if (active) {
            throw new InvalidStateTransitionException("equipment category", "ACTIVE", "activate");
        }
        active = true;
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
