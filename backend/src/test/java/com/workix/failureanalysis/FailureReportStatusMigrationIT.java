package com.workix.failureanalysis;

import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code V26__failure_report_status_follows_work_order} on a database that already has breakdowns in every stage of
 * repair. Runs the real migrations into a schema of its own.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class FailureReportStatusMigrationIT {

    static final Set<String> DONE = Set.of("COMPLETED", "CLOSED");

    @Autowired
    DataSource dataSource;

    @Autowired
    JdbcTemplate jdbc;

    String schema;
    UUID organization;
    UUID reporter;
    UUID equipment;
    int number;

    @Test
    void existingReportsGetTheStatusOfTheirWorkOrder() {
        schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
        migrate("19");
        organization = UUID.randomUUID();
        reporter = insert("app_user", "email, password_hash, full_name", "'sam@example.com', '{noop}x', 'Sam'");
        equipment = insert("equipment", "asset_code, name, criticality", "'PRS-01', 'Press', 'HIGH'");
        UUID open = report("OPEN", 5, 5);
        UUID cancelled = report("CANCELLED", 2, 2);
        UUID started = report("IN_PROGRESS", 2, 2);
        UUID onHold = report("ON_HOLD", 5, 2);
        UUID completed = report("COMPLETED", 2, 2);
        UUID closed = report("CLOSED", 3, 3);
        UUID closedAndSevere = report("CLOSED", 4, 1);
        UUID closedAndUnsafe = report("CLOSED", 1, 4);

        migrate("latest");

        assertThat(statusOf(open)).isEqualTo("REPORTED");
        assertThat(statusOf(cancelled)).isEqualTo("REPORTED");
        assertThat(statusOf(started)).isEqualTo("IN_REPAIR");
        assertThat(statusOf(onHold)).isEqualTo("IN_REPAIR");
        assertThat(statusOf(completed)).isEqualTo("RESOLVED");
        assertThat(statusOf(closed)).isEqualTo("CLOSED");
        assertThat(statusOf(closedAndSevere)).isEqualTo("RESOLVED");
        assertThat(statusOf(closedAndUnsafe)).isEqualTo("RESOLVED");

        jdbc.execute("drop schema " + schema + " cascade");
    }

    private void migrate(String target) {
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(schema)
                .target(target)
                .load()
                .migrate();
    }

    private UUID insert(String table, String columns, String values) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into %s.%s (id, created_at, updated_at, organization_id, %s) values (?, now(), now(), ?, %s)"
                .formatted(schema, table, columns, values), id, organization);
        return id;
    }

    private UUID report(String orderStatus, int severity, int safetyRisk) {
        number++;
        UUID order = insert("work_order", """
                number, title, type, source, equipment_id, priority, status, lead_technician_id, started_at,
                in_progress_since, hold_reason, completed_at, work_notes, parts_used, verified_by, verified_at,
                closed_at, cancelled_at, cancellation_reason""", """
                %d, 'Repair', 'CORRECTIVE', 'MANUAL', '%s', 'HIGH', '%s', %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s,
                %s""".formatted(number, equipment, orderStatus,
                when(!orderStatus.equals("OPEN"), "'" + reporter + "'"),
                when(!orderStatus.equals("OPEN"), "now()"),
                when(orderStatus.equals("IN_PROGRESS"), "now()"),
                when(orderStatus.equals("ON_HOLD"), "'OTHER'"),
                when(DONE.contains(orderStatus), "now()"),
                when(DONE.contains(orderStatus), "'Fixed'"),
                when(DONE.contains(orderStatus), "'None'"),
                when(orderStatus.equals("CLOSED"), "'" + reporter + "'"),
                when(orderStatus.equals("CLOSED"), "now()"),
                when(orderStatus.equals("CLOSED"), "now()"),
                when(orderStatus.equals("CANCELLED"), "now()"),
                when(orderStatus.equals("CANCELLED"), "'Duplicate'")));
        return insert("failure_report", """
                number, equipment_id, failed_at, symptoms, equipment_stopped, category, reported_severity,
                reported_impact, reported_safety_risk, severity, production_impact, safety_risk, reported_by,
                work_order_id""",
                "%1$d, '%2$s', now(), 'Leak', false, 'HYDRAULIC', %3$d, 1, %4$d, %3$d, 1, %4$d, '%5$s', '%6$s'"
                        .formatted(number, equipment, severity, safetyRisk, reporter, order));
    }

    /** The table's checks want each status to have its times and people. */
    private static String when(boolean condition, String sql) {
        return condition ? sql : "null";
    }

    private String statusOf(UUID report) {
        return jdbc.queryForObject("select status from " + schema + ".failure_report where id = ?", String.class,
                report);
    }
}
