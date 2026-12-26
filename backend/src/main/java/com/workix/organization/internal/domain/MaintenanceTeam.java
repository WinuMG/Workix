package com.workix.organization.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;

/** A group of employees who do maintenance together (US-03.3). Never deleted, so its history stays readable. */
@Entity
@Table(name = "maintenance_team")
public class MaintenanceTeam extends OrganizationOwnedEntity {

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected MaintenanceTeam() {
    }

    public MaintenanceTeam(String name, String description) {
        change(name, description);
    }

    public void change(String name, String description) {
        this.name = Objects.requireNonNull(name, "name").trim();
        this.description = FactoryDetails.blankToNull(description);
    }

    public void deactivate() {
        active = false;
    }

    public void activate() {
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
