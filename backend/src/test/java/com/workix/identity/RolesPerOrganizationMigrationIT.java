package com.workix.identity;

import com.workix.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code V7__identity_roles_per_organization} on a database that already has users (the test database is empty when
 * the application's migrations run, so they never see this case). Runs the real migrations into a schema of its own:
 * up to V6, adds Sprint 1 style users holding the shared roles, then migrates the rest.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class RolesPerOrganizationMigrationIT {

    @Autowired
    DataSource dataSource;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void existingOrganizationsGetTheirOwnCopyOfTheStandardRoles() {
        String schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
        migrate(schema, "6");
        UUID orgA = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        UUID adminOfA = user(schema, orgA, "SYSTEM_ADMIN");
        UUID technicianOfA = user(schema, orgA, "MAINTENANCE_TECHNICIAN");
        UUID technicianOfB = user(schema, orgB, "MAINTENANCE_TECHNICIAN");

        migrate(schema, "latest");

        for (UUID org : List.of(orgA, orgB)) {
            assertThat(jdbc.queryForList("select code from " + schema + ".role where organization_id = ? and standard",
                    String.class, org)).hasSize(6);
        }
        assertThat(jdbc.queryForObject("select count(*) from " + schema + ".role where organization_id is null",
                Long.class)).isZero();
        assertThat(roleOf(schema, adminOfA)).containsExactly(orgA + " SYSTEM_ADMIN");
        assertThat(roleOf(schema, technicianOfA)).containsExactly(orgA + " MAINTENANCE_TECHNICIAN");
        assertThat(roleOf(schema, technicianOfB)).containsExactly(orgB + " MAINTENANCE_TECHNICIAN");
        assertThat(jdbc.queryForList("""
                select rp.permission_code from %1$s.role_permission rp join %1$s.role r on r.id = rp.role_id
                where r.organization_id = ? and r.code = 'MAINTENANCE_TECHNICIAN'""".formatted(schema),
                String.class, orgB)).contains("WORK_ORDER_EXECUTE", "ORGANIZATION_READ");

        jdbc.execute("drop schema " + schema + " cascade");
    }

    private void migrate(String schema, String target) {
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(schema)
                .target(target)
                .load()
                .migrate();
    }

    private UUID user(String schema, UUID organization, String roleCode) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into %s.app_user (id, created_at, updated_at, version, organization_id, email, password_hash,
                                         full_name)
                values (?, now(), now(), 0, ?, ?, '{noop}x', 'Existing user')""".formatted(schema),
                id, organization, "existing-" + id + "@example.com");
        jdbc.update("insert into %1$s.user_role (user_id, role_id) select ?, id from %1$s.role where code = ?"
                .formatted(schema), id, roleCode);
        return id;
    }

    private List<String> roleOf(String schema, UUID userId) {
        return jdbc.queryForList("""
                select r.organization_id || ' ' || r.code from %1$s.user_role ur join %1$s.role r on r.id = ur.role_id
                where ur.user_id = ?""".formatted(schema), String.class, userId);
    }
}
