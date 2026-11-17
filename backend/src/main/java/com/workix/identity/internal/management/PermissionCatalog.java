package com.workix.identity.internal.management;

import com.workix.identity.Permission;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Every permission with its description, for the role editor's checklist. The same for every organization. */
@Component
public class PermissionCatalog {

    private final JdbcTemplate jdbc;

    PermissionCatalog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Entry(Permission code, String description) {
    }

    /** In the order of {@link Permission}, which groups related permissions. */
    public List<Entry> list() {
        Map<String, String> descriptions = new HashMap<>();
        jdbc.query("select code, description from permission",
                rs -> {
                    descriptions.put(rs.getString("code"), rs.getString("description"));
                });
        return Arrays.stream(Permission.values())
                .map(permission -> new Entry(permission, descriptions.getOrDefault(permission.name(), permission.name())))
                .toList();
    }
}
