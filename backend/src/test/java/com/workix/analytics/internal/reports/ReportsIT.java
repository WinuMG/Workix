package com.workix.analytics.internal.reports;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.organization.OrganizationTestSupport.Registered;
import com.workix.testsupport.MutableClock;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Report files over the API and a real database (US-12.3, US-12.4): every report as CSV and PDF, the row limit, and
 * the files made in the background with their notification, owner and expiry. The factory is in Colombo, 5:30 ahead of
 * UTC; now is {@link IdentityTestSupport#T0}, Monday 2 November 2026 at 13:30 there.
 */
@SpringBootTest(properties = "workix.reports.synchronous-row-limit=20")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class ReportsIT {

    static final String PATH = "/api/v1/reports";
    static final String EXPORTS = PATH + "/exports";
    static final String OCTOBER = "from=2026-10-01&to=2026-10-31";
    static final List<String> REPORTS = List.of("equipment-history", "downtime", "maintenance-performance",
            "inventory-movements", "capa-status");

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ReportExportCleanupJob cleanup;

    UUID organization;
    UserAccount managerAccount;
    UserAccount colleagueAccount;
    String administrator;
    String manager;
    String storekeeper;
    String press;
    String pump;
    int number;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        number = 1000;
        Registered registered = OrganizationTestSupport.registerAndLogIn(mvc);
        organization = registered.organizationId();
        administrator = registered.token();
        String settings = body(call(administrator, get("/api/v1/settings"), null));
        call(administrator, put("/api/v1/settings"), JsonPath.parse(settings)
                .set("$.settings.defaultDowntimeCostPerHour", 100).delete("$.updatedAt").jsonString())
                .andExpect(status().isOk());
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        colleagueAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        manager = logIn(managerAccount);
        storekeeper = logIn(testUsers.create(organization, "INVENTORY_MANAGER"));
        String department = id(call(administrator, post("/api/v1/departments"),
                "{\"name\":\"Press shop\",\"code\":\"PRESS\"}").andExpect(status().isCreated()));
        press = equipment("PRS-01", "Main press", ",\"departmentId\":\"" + department + "\"");
        pump = equipment("PMP-01", "Cooling pump", "");
    }

    String logIn(UserAccount user) throws Exception {
        return JsonPath.read(body(IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk())), "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    String equipment(String code, String name, String extra) throws Exception {
        return id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"%s","name":"%s","criticality":"HIGH"%s}""".formatted(code, name, extra))
                .andExpect(status().isCreated()));
    }

    static OffsetDateTime at(String moment) {
        return moment == null ? null : Instant.parse(moment).atOffset(ZoneOffset.UTC);
    }

    /** A breakdown that stopped the equipment, as history: its report and the downtime it caused. */
    UUID breakdown(String equipment, String start, String end, String symptoms) {
        UUID report = UUID.randomUUID();
        jdbc.update("""
                insert into failure_report (id, created_at, updated_at, organization_id, number, equipment_id, failed_at,
                    symptoms, equipment_stopped, category, status, reported_severity, reported_impact,
                    reported_safety_risk, severity, production_impact, safety_risk, reported_by)
                values (?, now(), now(), ?, ?, ?, ?, ?, true, 'HYDRAULIC', 'REPORTED', 3, 3, 2, 3, 3, 2, ?)""",
                report, organization, number++, UUID.fromString(equipment), at(start), symptoms,
                managerAccount.getId());
        downtime(equipment, start, end, "BREAKDOWN", report);
        return report;
    }

    void downtime(String equipment, String start, String end, String reason, UUID report) {
        jdbc.update("""
                insert into downtime_event (id, created_at, updated_at, organization_id, equipment_id, started_at,
                    ended_at, reason, production_impact, source, failure_report_id)
                values (?, now(), now(), ?, ?, ?, ?, ?, 'STOPPED', 'MANUAL', ?)""",
                UUID.randomUUID(), organization, UUID.fromString(equipment), at(start), at(end), reason, report);
    }

    void october() {
        breakdown(press, "2026-10-28T04:30:00Z", "2026-10-28T10:30:00Z", "=Leak, left side");
        // From 20:00 on 31 October until 04:00 the next day in Colombo: half of it is October's.
        downtime(pump, "2026-10-31T14:30:00Z", "2026-10-31T22:30:00Z", "PLANNED_MAINTENANCE", null);
    }

    MockHttpServletResponse download(String pathAndQuery) throws Exception {
        return call(manager, get(PATH + pathAndQuery), null).andExpect(status().isOk()).andReturn().getResponse();
    }

    static List<CSVRecord> parse(MockHttpServletResponse response) throws IOException {
        assertThat(response.getContentType()).isEqualTo("text/csv;charset=UTF-8");
        assertThat(response.getContentLength()).isEqualTo(response.getContentAsByteArray().length);
        String csv = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\uFEFF");
        return CSVParser.parse(csv.substring(1), CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true)
                .get()).getRecords();
    }

    List<CSVRecord> csv(String pathAndQuery) throws Exception {
        return parse(download(pathAndQuery));
    }

    @Test
    void equipmentHistory() throws Exception {
        october();

        MockHttpServletResponse response = download("/equipment-history?" + OCTOBER);
        assertThat(response.getHeader("Content-Disposition"))
                .isEqualTo("attachment; filename=\"equipment-history_2026-10-01_2026-10-31.csv\"");
        List<CSVRecord> rows = parse(response);
        assertThat(rows).extracting(row -> row.get("Date") + " " + row.get("Asset code") + " " + row.get("Record"))
                .containsExactlyInAnyOrder("2026-10-28 10:00 PRS-01 Breakdown", "2026-10-28 10:00 PRS-01 Downtime",
                        "2026-10-31 20:00 PMP-01 Downtime");
        assertThat(rows.getFirst().get("Record")).as("the cause before its effect").isEqualTo("Breakdown");
        assertThat(rows.getFirst().get("Description")).as("not a formula").isEqualTo("'=Leak, left side");
        assertThat(rows.getFirst().get("Category")).isEqualTo("Hydraulic");

        assertThat(csv("/equipment-history?" + OCTOBER + "&equipmentId=" + pump))
                .singleElement().satisfies(row -> assertThat(row.get("Equipment")).isEqualTo("Cooling pump"));
        assertThat(csv("/equipment-history?from=2026-09-01&to=2026-09-30")).isEmpty();
    }

    @Test
    void downtimeWithTheHoursInThePeriodAndTheirCost() throws Exception {
        october();

        List<CSVRecord> rows = csv("/downtime?" + OCTOBER);
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().toMap()).containsEntry("Asset code", "PRS-01")
                .containsEntry("Department", "Press shop").containsEntry("Reason", "Breakdown")
                .containsEntry("Planned", "No").containsEntry("Failure category", "Hydraulic")
                .containsEntry("Started", "2026-10-28 10:00").containsEntry("Ended", "2026-10-28 16:00")
                .containsEntry("Hours in period", "6.00").containsEntry("Cost (LKR)", "600.00");
        assertThat(rows.get(1).toMap()).containsEntry("Planned", "Yes").containsEntry("Hours in period", "4.00")
                .containsEntry("Cost (LKR)", "0.00");

        String department = jdbc.queryForObject("select department_id::text from equipment where id = ?",
                String.class, UUID.fromString(press));
        assertThat(csv("/downtime?" + OCTOBER + "&departmentId=" + department)).singleElement()
                .satisfies(row -> assertThat(row.get("Asset code")).isEqualTo("PRS-01"));
    }

    @Test
    void maintenancePerformancePerMachineAndInTotal() throws Exception {
        october();
        call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Replace the seal","priority":"LOW"}"""
                .formatted(press)).andExpect(status().isCreated());

        List<CSVRecord> rows = csv("/maintenance-performance?" + OCTOBER);
        assertThat(rows).extracting(row -> row.get("Equipment"))
                .containsExactly("Cooling pump", "Main press", "All equipment");
        // October has 744 hours: 738 without the 6 of the breakdown.
        assertThat(rows.get(1).toMap()).containsEntry("Open work orders", "1").containsEntry("Failures", "1")
                .containsEntry("MTBF (h)", "738.00").containsEntry("Repairs", "1").containsEntry("MTTR (h)", "6.00")
                .containsEntry("Availability (%)", "99.2").containsEntry("Compliance (%)", "")
                .containsEntry("Unplanned downtime (h)", "6.00").containsEntry("Downtime cost (LKR)", "600.00");
        assertThat(rows.get(0).toMap()).containsEntry("Failures", "0").containsEntry("MTBF (h)", "");
        assertThat(rows.getLast().toMap()).containsEntry("Asset code", "").containsEntry("Open work orders", "1")
                .containsEntry("Failures", "1").containsEntry("MTTR (h)", "6.00");
        assertThat(csv("/maintenance-performance?" + OCTOBER + "&equipmentId=" + press)).hasSize(1);
    }

    @Test
    void inventoryMovements() throws Exception {
        String bearing = part("BRG-6204");
        part("FLT-10");
        call(storekeeper, post("/api/v1/parts/" + bearing + "/adjustments"),
                "{\"change\":-4,\"reason\":\"COUNT_CORRECTION\",\"notes\":\"Yearly count\"}")
                .andExpect(status().isOk());

        // A report ends now, so what happens at this very moment is in the next one.
        clock.advance(Duration.ofMinutes(1));

        assertThat(csv("/inventory-movements")).hasSize(3);
        List<CSVRecord> rows = csv("/inventory-movements?from=2026-11-01&to=2026-11-02&partId=" + bearing);
        assertThat(rows).hasSize(2);
        CSVRecord adjustment = rows.stream().filter(row -> row.get("Movement").equals("Adjustment")).findFirst()
                .orElseThrow();
        assertThat(adjustment.toMap()).containsEntry("Date", "2026-11-02 13:30")
                .containsEntry("Part number", "BRG-6204").containsEntry("Quantity", "-4.000")
                .containsEntry("Value (LKR)", "-10.00").containsEntry("Stock after", "6.000")
                .containsEntry("Reason", "Count correction").containsEntry("Notes", "Yearly count")
                .containsEntry("Work order", "");
        assertThat(adjustment.get("By")).isNotBlank();
    }

    String part(String partNumber) throws Exception {
        return id(call(storekeeper, post("/api/v1/parts"), """
                {"partNumber":"%s","name":"Part %s","unit":"EA","openingQuantity":10,"openingUnitCost":2.5}"""
                .formatted(partNumber, partNumber)).andExpect(status().isCreated()));
    }

    @Test
    void capaStatus() throws Exception {
        UUID failure = breakdown(press, "2026-10-28T04:30:00Z", "2026-10-28T10:30:00Z", "Leak");
        UUID investigation = UUID.fromString(id(call(manager, post("/api/v1/investigations"),
                "{\"failureReportId\":\"" + failure + "\"}").andExpect(status().isCreated())));
        action(investigation, "Replace the seal", "2026-10-30", "OPEN");
        action(investigation, "Check every press", "2026-12-01", "IN_PROGRESS");

        List<CSVRecord> rows = csv("/capa-status");
        assertThat(rows).extracting(row -> row.get("Action") + " " + row.get("Due") + " " + row.get("Status") + " "
                + row.get("Overdue")).containsExactly("Replace the seal 2026-10-30 Open Yes",
                "Check every press 2026-12-01 In progress No");
        assertThat(rows.getFirst().get("Investigation")).startsWith("INV-");
        assertThat(rows.getFirst().get("Asset code")).isEqualTo("PRS-01");
        assertThat(csv("/capa-status?from=2026-11-01")).hasSize(1);
        assertThat(csv("/capa-status?status=OPEN&equipmentId=" + press)).hasSize(1);
        assertThat(csv("/capa-status?equipmentId=" + pump)).isEmpty();
    }

    void action(UUID investigation, String description, String due, String status) {
        jdbc.update("""
                insert into capa_action (id, created_at, updated_at, organization_id, investigation_id, type,
                    description, owner_id, due_date, status, created_by)
                values (?, now(), now(), ?, ?, 'CORRECTIVE', ?, ?, ?::date, ?, ?)""", UUID.randomUUID(), organization,
                investigation, description, managerAccount.getId(), due, status, managerAccount.getId());
    }

    @Test
    void everyReportAsPdf() throws Exception {
        october();
        for (String report : REPORTS) {
            MockHttpServletResponse response = download("/" + report + "?format=pdf&" + OCTOBER);
            assertThat(response.getContentType()).isEqualTo("application/pdf");
            assertThat(response.getHeader("Content-Disposition")).contains(report + "_2026-10-01_2026-10-31.pdf");
            assertThat(PdfReportWriterTest.pages(response.getContentAsByteArray()).getFirst()).as(report)
                    .contains("report", "1 Oct 2026 to 31 Oct 2026", "Made on 2026-11-02 13:30 (Asia/Colombo)");
        }
    }

    @Test
    void whatCannotBeReportedIsRefused() throws Exception {
        String unknown = UUID.randomUUID().toString();
        refused("/staff", 404, "NOT_FOUND");
        refused("/downtime?format=xls", 400, "VALIDATION_FAILED");
        refused("/downtime?partId=" + unknown, 422, "REPORT_FILTER_NOT_SUPPORTED");
        refused("/downtime?from=2026-10-31&to=2026-10-01", 422, "INVALID_PERIOD");
        for (String query : List.of("/downtime?equipmentId=", "/equipment-history?equipmentId=",
                "/maintenance-performance?equipmentId=", "/capa-status?equipmentId=", "/downtime?departmentId=",
                "/inventory-movements?partId=")) {
            refused(query + unknown, 404, "NOT_FOUND");
        }
        call(manager, post(EXPORTS), "{\"type\":\"staff\",\"format\":\"csv\"}").andExpect(status().isBadRequest());
        call(manager, post(EXPORTS), "{\"type\":\"downtime\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    void refused(String pathAndQuery, int status, String code) throws Exception {
        call(manager, get(PATH + pathAndQuery), null).andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void onlyPeopleWhoMaySeeReportsGetThem() throws Exception {
        String technician = logIn(testUsers.create(organization, "MAINTENANCE_TECHNICIAN"));
        for (String path : List.of("/downtime", "/exports", "/exports/" + UUID.randomUUID(),
                "/exports/" + UUID.randomUUID() + "/file")) {
            call(technician, get(PATH + path), null).andExpect(status().isForbidden());
            mvc.perform(get(PATH + path)).andExpect(status().isUnauthorized());
        }
        call(technician, post(EXPORTS), "{\"type\":\"downtime\",\"format\":\"csv\"}")
                .andExpect(status().isForbidden());
    }

    /** Another organization's records are in no report, and its ids are not found. */
    @Test
    void reportsAreAboutOneOrganization() throws Exception {
        october();
        String other = logIn(testUsers.create(OrganizationTestSupport.registerAndLogIn(mvc).organizationId(),
                "MAINTENANCE_MANAGER"));
        for (String report : REPORTS) {
            List<CSVRecord> rows = parse(call(other, get(PATH + "/" + report + "?" + OCTOBER), null)
                    .andExpect(status().isOk()).andReturn().getResponse());
            assertThat(rows).as(report).allSatisfy(row -> assertThat(row.toList()).contains("All equipment"));
        }
        call(other, get(PATH + "/downtime?equipmentId=" + press), null).andExpect(status().isNotFound());
    }

    // --- Made in the background -----------------------------------------------------------------------------------

    String request(String json) throws Exception {
        return id(call(manager, post(EXPORTS), json).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.fileName").doesNotExist()));
    }

    void waitUntilReady(String export) {
        await().atMost(Duration.ofSeconds(20)).until(() -> "READY".equals(jdbc.queryForObject(
                "select status from report_export where id = ?", String.class, UUID.fromString(export))));
    }

    @Test
    void aLargeReportIsMadeInTheBackground() throws Exception {
        for (int i = 0; i < 25; i++) {
            downtime(press, "2026-10-%02dT04:30:00Z".formatted(i + 1), "2026-10-%02dT05:30:00Z".formatted(i + 1),
                    "UTILITY_FAILURE", null);
        }
        call(manager, get(PATH + "/downtime?" + OCTOBER), null).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REPORT_TOO_LARGE"));

        String export = request("{\"type\":\"downtime\",\"format\":\"csv\",\"from\":\"2026-10-01\","
                + "\"to\":\"2026-10-31\",\"equipmentId\":\"" + press + "\"}");
        waitUntilReady(export);

        call(manager, get(EXPORTS + "/" + export), null)
                .andExpect(jsonPath("$.type").value("downtime"))
                .andExpect(jsonPath("$.title").value("Downtime"))
                .andExpect(jsonPath("$.format").value("csv"))
                .andExpect(jsonPath("$.summary").value("1 Oct 2026 to 31 Oct 2026, PRS-01 Main press"))
                .andExpect(jsonPath("$.rowCount").value(25))
                .andExpect(jsonPath("$.expiresAt").value("2026-11-09T08:00:00Z"));
        MockHttpServletResponse file = download("/exports/" + export + "/file");
        assertThat(file.getHeader("Content-Disposition")).contains("downtime_2026-10-01_2026-10-31.csv");
        assertThat(parse(file)).hasSize(25);

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                call(manager, get("/api/v1/notifications"), null)
                        .andExpect(jsonPath("$.content[0].type").value("REPORT_EXPORT"))
                        .andExpect(jsonPath("$.content[0].title").value("Downtime report is ready")));
        assertThat(jdbc.queryForList("select action from audit_log where entity_id = ?", String.class,
                UUID.fromString(export))).containsExactlyInAnyOrder("REPORT_REQUESTED", "REPORT_READY");
    }

    /** The file is stored in pieces of 1 MiB; it has to come out as it went in. */
    @Test
    void aFileOfSeveralPiecesComesOutWhole() throws Exception {
        jdbc.update("""
                insert into failure_report (id, created_at, updated_at, organization_id, number, equipment_id, failed_at,
                    symptoms, equipment_stopped, category, status, reported_severity, reported_impact,
                    reported_safety_risk, severity, production_impact, safety_risk, reported_by)
                select gen_random_uuid(), now(), now(), ?, 5000 + n, ?, timestamptz '2026-08-01T00:00:00Z'
                           + n * interval '30 minutes', repeat('Leaking seal ', 70) || n, false, 'HYDRAULIC',
                       'REPORTED', 3, 3, 2, 3, 3, 2, ?
                from generate_series(1, 3000) n""", organization, UUID.fromString(press), managerAccount.getId());
        String export = request("{\"type\":\"equipment-history\",\"format\":\"csv\",\"from\":\"2026-07-01\"}");
        waitUntilReady(export);

        assertThat(jdbc.queryForObject("select count(*) from report_export_chunk where export_id = ?", Integer.class,
                UUID.fromString(export))).isGreaterThan(2);
        List<CSVRecord> rows = parse(download("/exports/" + export + "/file"));
        assertThat(rows).hasSize(3000);
        assertThat(rows).extracting(row -> row.get("Date")).isSorted().doesNotHaveDuplicates();
    }

    @Test
    void exportsArePersonal() throws Exception {
        String first = request("{\"type\":\"capa-status\",\"format\":\"csv\"}");
        clock.advance(Duration.ofMinutes(1));
        String second = request("{\"type\":\"maintenance-performance\",\"format\":\"pdf\"}");
        waitUntilReady(first);
        waitUntilReady(second);
        call(manager, get(EXPORTS), null).andExpect(jsonPath("$.content[*].id", contains(second, first)));

        String colleague = logIn(colleagueAccount);
        String stranger = logIn(testUsers.create(OrganizationTestSupport.registerAndLogIn(mvc).organizationId(),
                "MAINTENANCE_MANAGER"));
        for (String other : List.of(colleague, stranger)) {
            call(other, get(EXPORTS), null).andExpect(jsonPath("$.totalElements").value(0));
            call(other, get(EXPORTS + "/" + first), null).andExpect(status().isNotFound());
            call(other, get(EXPORTS + "/" + first + "/file"), null).andExpect(status().isNotFound());
        }
    }

    /** An export nobody is making, as if the application had stopped. */
    UUID pending(Instant requestedAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into report_export (id, created_at, updated_at, organization_id, requested_by, requested_at,
                    report_type, format, summary)
                values (?, now(), now(), ?, ?, ?, 'CAPA_STATUS', 'CSV', 'all due dates')""", id, organization,
                managerAccount.getId(), requestedAt.atOffset(ZoneOffset.UTC));
        return id;
    }

    @Test
    void someoneWaitsForFiveFilesAtMost() throws Exception {
        for (int i = 0; i < 5; i++) {
            pending(T0);
        }
        call(manager, post(EXPORTS), "{\"type\":\"downtime\",\"format\":\"csv\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("TOO_MANY_EXPORTS"));
        call(logIn(colleagueAccount), post(EXPORTS), "{\"type\":\"downtime\",\"format\":\"csv\"}")
                .andExpect(status().isCreated());
    }

    @Test
    void theCleanUpDeletesExpiredFilesAndGivesUpOnAbandonedOnes() throws Exception {
        String export = request("{\"type\":\"capa-status\",\"format\":\"csv\"}");
        waitUntilReady(export);
        clock.advance(Duration.ofDays(7));
        UUID abandoned = pending(clock.instant().minus(Duration.ofHours(3)));
        UUID recent = pending(clock.instant().minus(Duration.ofHours(1)));
        manager = logIn(managerAccount);

        cleanup.cleanUp();

        call(manager, get(EXPORTS + "/" + export), null).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from report_export_chunk where export_id = ?", Integer.class,
                UUID.fromString(export))).isZero();
        call(manager, get(EXPORTS + "/" + abandoned), null).andExpect(jsonPath("$.status").value("FAILED"));
        call(manager, get(EXPORTS + "/" + recent), null).andExpect(jsonPath("$.status").value("PENDING"));
        for (UUID notReady : List.of(abandoned, recent)) {
            call(manager, get(EXPORTS + "/" + notReady + "/file"), null)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("EXPORT_NOT_READY"));
        }
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(jdbc.queryForList(
                "select title from notification where organization_id = ? and target_id = ?", String.class,
                organization, abandoned)).containsExactly("CAPA status report could not be made"));
    }
}
