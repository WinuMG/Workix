package com.workix.organization.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

/**
 * A department of the organization. Never deleted, because equipment and people refer to it: deactivated instead.
 * Its downtime cost per hour applies to equipment without its own rate, before the organization default (FR-02).
 */
@Entity
@Table(name = "department")
public class Department extends OrganizationOwnedEntity {

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "code", length = 20)
    private String code;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "downtime_cost_per_hour", precision = 14, scale = 2)
    private BigDecimal downtimeCostPerHour;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected Department() {
    }

    public Department(String name, String code, String description, BigDecimal downtimeCostPerHour) {
        change(name, code, description, downtimeCostPerHour);
    }

    public void change(String name, String code, String description, BigDecimal downtimeCostPerHour) {
        this.name = Objects.requireNonNull(name, "name").trim();
        this.code = normalizeCode(code);
        this.description = FactoryDetails.blankToNull(description);
        this.downtimeCostPerHour = downtimeCostPerHour;
    }

    /** Codes are compared in upper case; a blank code means none. */
    public static String normalizeCode(String code) {
        return code == null || code.isBlank() ? null : code.trim().toUpperCase(Locale.ROOT);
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

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getDowntimeCostPerHour() {
        return downtimeCostPerHour;
    }

    public boolean isActive() {
        return active;
    }
}
