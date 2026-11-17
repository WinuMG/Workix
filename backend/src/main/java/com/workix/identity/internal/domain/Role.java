package com.workix.identity.internal.domain;

import com.workix.identity.Permission;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * A named bundle of permissions of one organization, for example {@code MAINTENANCE_TECHNICIAN}. Every organization
 * gets a copy of the six standard roles when it is registered ({@code standard}); those can be edited but not
 * deleted. Administrators can add their own roles.
 * <p>
 * The {@code code} never changes: it is what the access token's {@code roles} claim carries.
 */
@Entity
@Table(name = "role")
public class Role extends OrganizationOwnedEntity {

    @Column(name = "code", nullable = false, length = 64, updatable = false)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", nullable = false, length = 255)
    private String description;

    @Column(name = "standard", nullable = false, updatable = false)
    private boolean standard;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "role_permission", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "permission_code", nullable = false, length = 64)
    @Enumerated(EnumType.STRING)
    private Set<Permission> permissions = new HashSet<>();

    protected Role() {
    }

    public Role(String code, String name, String description, boolean standard, Collection<Permission> permissions) {
        this.code = Objects.requireNonNull(code, "code");
        this.name = Objects.requireNonNull(name, "name");
        this.description = Objects.requireNonNull(description, "description");
        this.standard = standard;
        this.permissions.addAll(permissions);
    }

    public void describe(String name, String description) {
        this.name = Objects.requireNonNull(name, "name");
        this.description = Objects.requireNonNull(description, "description");
    }

    public void replacePermissions(Collection<Permission> permissions) {
        this.permissions.clear();
        this.permissions.addAll(permissions);
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isStandard() {
        return standard;
    }

    public Set<Permission> getPermissions() {
        return permissions.isEmpty()
                ? Collections.emptySet()
                : Collections.unmodifiableSet(EnumSet.copyOf(permissions));
    }
}
