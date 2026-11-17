package com.workix.identity.internal.management;

import com.workix.identity.Permission;
import com.workix.identity.internal.domain.Role;
import com.workix.identity.internal.domain.RoleRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Copies the six standard roles (the global {@code standard_role} template, which follows the access matrix of
 * specification 5.2) into the current organization.
 */
@Component
public class StandardRoles {

    public static final String SYSTEM_ADMIN = "SYSTEM_ADMIN";

    private final RoleRepository roles;
    private final JdbcTemplate jdbc;

    StandardRoles(RoleRepository roles, JdbcTemplate jdbc) {
        this.roles = roles;
        this.jdbc = jdbc;
    }

    /**
     * Gives the current organization its standard roles unless it already has roles. Runs in the caller's
     * organization scope and transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void provision() {
        if (roles.count() > 0) {
            return;
        }
        List<Role> copies = new ArrayList<>();
        templates().forEach((code, template) ->
                copies.add(new Role(code, template.name(), template.description(), true, template.permissions())));
        roles.saveAll(copies);
    }

    /** code -> template. The template tables are global, so plain SQL without an organization filter is right. */
    private Map<String, Template> templates() {
        Map<String, Template> templates = new LinkedHashMap<>();
        jdbc.query("select code, name, description from standard_role order by code", rs -> {
            templates.put(rs.getString("code"), new Template(rs.getString("name"), rs.getString("description"),
                    EnumSet.noneOf(Permission.class)));
        });
        jdbc.query("select role_code, permission_code from standard_role_permission", rs -> {
            templates.get(rs.getString("role_code")).permissions()
                    .add(Permission.valueOf(rs.getString("permission_code")));
        });
        return templates;
    }

    private record Template(String name, String description, Set<Permission> permissions) {
    }
}
