package com.workix.equipment.internal.domain;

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
