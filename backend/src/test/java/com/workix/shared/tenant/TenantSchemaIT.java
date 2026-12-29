package com.workix.shared.tenant;

import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Table;
import jakarta.persistence.metamodel.EntityType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The database follows the multi-tenancy rules of specification 8.4 and 10.2, checked on the real schema that
 * Flyway built. A new table fails this test until it carries {@code organization_id} or is listed below as global.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class TenantSchemaIT {

    /** Tables that do not belong to one organization, and why. */
    static final Map<String, String> GLOBAL_TABLES = Map.ofEntries(
            Map.entry("flyway_schema_history", "Flyway's migration history"),
            Map.entry("permission", "the permission catalogue is the same for every organization"),
            Map.entry("standard_role", "template of the six standard roles, copied into each new organization"),
            Map.entry("standard_role_permission", "what each standard role template may do"),
            Map.entry("role_permission", "join table; rows are only reachable through an organization-owned role"),
            Map.entry("user_role", "join table; rows are only reachable through an organization-owned user"),
            Map.entry("event_publication", "event registry (outbox); events carry their organization in the payload"),
            Map.entry("shedlock", "scheduled job locks are per job, not per organization"),
            Map.entry("test_sample_record", "test fixture for BaseEntity (tests only)"),
            Map.entry("test_sample_event", "test fixture for BaseEntity (tests only)"));

    /**
     * Indexes that start with the id of the entity a row belongs to: Hibernate reads an entity's lists by that id
     * alone. Rows are only reachable through their entity, which was found within the organization.
     */
    static final Set<String> INDEXES_BY_PARENT = Set.of(
            "ix_work_order_task_work_order", "ix_work_order_assignment_work_order",
            "ix_work_order_status_history_work_order", "ix_work_order_labor_work_order",
            "ix_work_order_note_work_order", "ix_maintenance_schedule_task_schedule",
            "ix_investigation_failure_investigation", "ix_investigation_why_investigation",
            "ix_investigation_finding_investigation", "ix_purchase_request_line_purchase_request",
            "ix_recommendation_action_recommendation");

    /**
     * Unique constraints that are deliberately global, and why. Any other unique constraint on an
     * organization-owned table must include organization_id, otherwise organization B could learn which values A
     * uses from "already exists" answers.
     */
    static final Map<String, String> GLOBAL_UNIQUE_CONSTRAINTS = Map.of(
            "uk_app_user_email", "users log in with email only, so an email identifies one user in the whole system",
            "uk_refresh_token_hash", "hash of a random 256-bit secret; never chosen by a user, so it reveals nothing");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @Test
    void everyOtherTableIsOrganizationOwned() {
        List<String> problems = new ArrayList<>();
        for (String table : organizationOwnedTables()) {
            Map<String, Object> column = jdbc.queryForList("""
                    select data_type, is_nullable from information_schema.columns
                    where table_schema = 'public' and table_name = ? and column_name = 'organization_id'""", table)
                    .stream().findFirst().orElse(null);
            if (column == null) {
                problems.add(table + ": no organization_id column (add it, or list the table in GLOBAL_TABLES)");
            } else if (!"uuid".equals(column.get("data_type")) || !"NO".equals(column.get("is_nullable"))) {
                problems.add(table + ": organization_id must be uuid NOT NULL");
            }
        }
        assertThat(problems).isEmpty();
    }

    @Test
    void indexesOfOrganizationOwnedTablesStartWithOrganizationId() {
        List<String> problems = new ArrayList<>();
        for (String table : organizationOwnedTables()) {
            List<Map<String, Object>> indexes = indexes(table);
            if (indexes.stream().noneMatch(index -> "organization_id".equals(index.get("first_column")))) {
                problems.add(table + ": no index starting with organization_id");
            }
            for (Map<String, Object> index : indexes) {
                String name = (String) index.get("name");
                if (!"organization_id".equals(index.get("first_column"))
                        && !GLOBAL_UNIQUE_CONSTRAINTS.containsKey(name) && !INDEXES_BY_PARENT.contains(name)) {
                    problems.add(table + ": index " + name + " does not start with organization_id");
                }
            }
        }
        assertThat(problems).isEmpty();
    }

    @Test
    void uniqueConstraintsOfOrganizationOwnedTablesIncludeOrganizationId() {
        List<String> problems = new ArrayList<>();
        for (String table : organizationOwnedTables()) {
            for (Map<String, Object> index : indexes(table)) {
                String name = (String) index.get("name");
                if (Boolean.TRUE.equals(index.get("is_unique"))
                        && !Boolean.TRUE.equals(index.get("has_organization_id"))
                        && !GLOBAL_UNIQUE_CONSTRAINTS.containsKey(name)) {
                    problems.add(table + ": unique " + name + " does not include organization_id");
                }
            }
        }
        assertThat(problems).isEmpty();
    }

    @Test
    void entitiesOfOrganizationOwnedTablesExtendTheOrganizationBaseClasses() {
        Set<String> owned = Set.copyOf(organizationOwnedTables());
        List<String> problems = new ArrayList<>();
        for (EntityType<?> entity : entityManagerFactory.getMetamodel().getEntities()) {
            Class<?> type = entity.getJavaType();
            Table table = type.getAnnotation(Table.class);
            if (table == null) {
                problems.add(type.getName() + ": missing @Table");
                continue;
            }
            boolean extendsBase = TenantRepositoryGuard.isOrganizationOwned(type);
            if (owned.contains(table.name()) && !extendsBase) {
                problems.add(type.getName() + ": table " + table.name()
                        + " is organization-owned; extend OrganizationOwnedEntity or OrganizationOwnedRecord");
            }
            if (!owned.contains(table.name()) && extendsBase) {
                problems.add(type.getName() + ": table " + table.name() + " is global but the entity is not");
            }
        }
        assertThat(problems).isEmpty();
    }

    @Test
    void globalTablesExist() {
        List<String> tables = allTables();
        assertThat(GLOBAL_TABLES.keySet()).as("stale entries in GLOBAL_TABLES").allMatch(tables::contains);
    }

    private List<String> organizationOwnedTables() {
        return allTables().stream().filter(table -> !GLOBAL_TABLES.containsKey(table)).toList();
    }

    private List<String> allTables() {
        return jdbc.queryForList("""
                select table_name from information_schema.tables
                where table_schema = 'public' and table_type = 'BASE TABLE' order by table_name""", String.class);
    }

    /** Non-primary-key indexes (unique constraints are indexes too) with their first column. */
    private List<Map<String, Object>> indexes(String table) {
        return jdbc.queryForList("""
                select ic.relname as name, i.indisunique as is_unique,
                       (select a.attname from pg_attribute a
                         where a.attrelid = i.indrelid and a.attnum = i.indkey[0]) as first_column,
                       exists (select 1 from pg_attribute a
                                where a.attrelid = i.indrelid and a.attnum = any (i.indkey)
                                  and a.attname = 'organization_id') as has_organization_id
                from pg_index i
                join pg_class tc on tc.oid = i.indrelid
                join pg_class ic on ic.oid = i.indexrelid
                join pg_namespace n on n.oid = tc.relnamespace
                where n.nspname = 'public' and tc.relname = ? and not i.indisprimary""", table);
    }
}
