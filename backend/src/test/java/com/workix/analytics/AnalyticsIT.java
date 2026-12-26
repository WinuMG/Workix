package com.workix.analytics;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.organization.OrganizationTestSupport.Registered;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reliability figures, maintenance cost and the management dashboard over the API and a real database (US-12.1,
 * US-12.2). The factory is in Colombo, 5:30 ahead of UTC; now is {@link IdentityTestSupport#T0}, Monday
 * 2 November 2026 at 13:30 there. The formulas themselves are tested in {@code ReliabilityCalculatorTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class AnalyticsIT {

    static final String PATH = "/api/v1/analytics";
    /** Monday to Sunday before now: 7 x 24 = 168 scheduled hours per machine. */
    static final String LAST_WEEK = "from=2026-10-26&to=2026-11-01";

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UserAccount managerAccount;
    UserAccount technicianAccount;
    String manager;
    String technician;
    String press;
    String pump;
    int number;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        number = 1000;
        Registered registered = OrganizationTestSupport.registerAndLogIn(mvc);
        organization = registered.organizationId();
        String settings = body(call(registered.token(), get("/api/v1/settings"), null));
        call(registered.token(), put("/api/v1/settings"), JsonPath.parse(settings)
                .set("$.settings.defaultDowntimeCostPerHour", 100)
                .set("$.settings.laborRatePerHour", 500)
                .delete("$.updatedAt").jsonString()).andExpect(status().isOk());
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        technicianAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        logIn();
        press = equipment("PRS-01", "Main press", ",\"downtimeCostPerHour\":150");
        pump = equipment("PMP-01", "Cooling pump", "");
    }

    void logIn() throws Exception {
        manager = logIn(managerAccount);
        technician = logIn(technicianAccount);
    }

    String logIn(UserAccount user) throws Exception {
        return JsonPath.read(body(IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk())), "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    ResultActions report(String pathAndQuery) throws Exception {
        return call(manager, get(PATH + pathAndQuery), null);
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
    void breakdown(String equipment, String start, String end) {
        UUID report = UUID.randomUUID();
        jdbc.update("""
                insert into failure_report (id, created_at, updated_at, organization_id, number, equipment_id, failed_at,
                    symptoms, equipment_stopped, category, status, reported_severity, reported_impact,
                    reported_safety_risk, severity, production_impact, safety_risk, reported_by)
                values (?, now(), now(), ?, ?, ?, ?, 'Leak', true, 'HYDRAULIC', 'REPORTED', 3, 3, 2, 3, 3, 2, ?)""",
                report, organization, number++, UUID.fromString(equipment), at(start), managerAccount.getId());
        downtime(equipment, start, end, "BREAKDOWN", report);
    }

    void downtime(String equipment, String start, String end, String reason, UUID report) {
        jdbc.update("""
                insert into downtime_event (id, created_at, updated_at, organization_id, equipment_id, started_at,
                    ended_at, reason, production_impact, source, failure_report_id)
                values (?, now(), now(), ?, ?, ?, ?, ?, 'STOPPED', 'MANUAL', ?)""",
                UUID.randomUUID(), organization, UUID.fromString(equipment), at(start), at(end), reason, report);
    }

    /** One week worked out by hand: 336 scheduled, 3 planned, 12 unplanned and so 321 operating hours. */
    void lastWeek() {
        // Sunday 20:00 until Monday 04:00 in Colombo: 4 hours are last week's, the failure is not.
        breakdown(press, "2026-10-25T14:30:00Z", "2026-10-25T22:30:00Z");
        breakdown(press, "2026-10-28T04:30:00Z", "2026-10-28T10:30:00Z");
        downtime(pump, "2026-10-29T04:30:00Z", "2026-10-29T07:30:00Z", "PLANNED_MAINTENANCE", null);
        downtime(pump, "2026-10-30T04:30:00Z", "2026-10-30T06:30:00Z", "UTILITY_FAILURE", null);
    }

    @Test
    void downtimeAndItsCost() throws Exception {
        lastWeek();

        report("/downtime-cost?" + LAST_WEEK)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.timeZone").value("Asia/Colombo"))
                .andExpect(jsonPath("$.currency").value("LKR"))
                .andExpect(jsonPath("$.plannedHours").value(3))
                .andExpect(jsonPath("$.unplannedHours").value(12))
                // The press has a rate of its own, the pump uses the organization's: 10 x 150 + 2 x 100.
                .andExpect(jsonPath("$.downtimeCost").value(1700))
                .andExpect(jsonPath("$.trend", hasSize(7)))
                .andExpect(jsonPath("$.trend[*].unplannedHours", contains(4.0, 0.0, 6.0, 0.0, 2.0, 0.0, 0.0)))
                .andExpect(jsonPath("$.trend[3].plannedHours").value(3))
                .andExpect(jsonPath("$.equipment[*].equipment.assetCode", contains("PRS-01", "PMP-01")))
                .andExpect(jsonPath("$.equipment[0].downtimeCost").value(1500))
                .andExpect(jsonPath("$.equipment[1].costPerHour").value(100));
    }

    @Test
    void reliabilityOfAllEquipmentAndOfOneMachine() throws Exception {
        lastWeek();

        // (4 + 6) / 2; the power cut on the pump was no repair.
        report("/mttr?" + LAST_WEEK)
                .andExpect(jsonPath("$.mttrHours").value(5))
                .andExpect(jsonPath("$.repairEvents").value(2))
                .andExpect(jsonPath("$.equipment", hasSize(1)));
        report("/mtbf?" + LAST_WEEK)
                .andExpect(jsonPath("$.mtbfHours").value(321))
                .andExpect(jsonPath("$.failures").value(1))
                .andExpect(jsonPath("$.noFailuresInPeriod").value(false));
        // 321 / 333 and, for the press alone, 158 / 168.
        report("/availability?" + LAST_WEEK)
                .andExpect(jsonPath("$.scheduledHours").value(336))
                .andExpect(jsonPath("$.operatingHours").value(321))
                .andExpect(jsonPath("$.availabilityPercent").value(96.4))
                .andExpect(jsonPath("$.equipment[0].equipment.assetCode").value("PRS-01"))
                .andExpect(jsonPath("$.equipment[0].availabilityPercent").value(94.0));

        report("/mtbf?" + LAST_WEEK + "&equipmentId=" + pump)
                .andExpect(jsonPath("$.mtbfHours").value(nullValue()))
                .andExpect(jsonPath("$.noFailuresInPeriod").value(true));
    }

    void read(String equipment, String moment, String hours) {
        jdbc.update("""
                insert into meter_reading (id, created_at, organization_id, equipment_id, read_at, reading, running_hours)
                values (gen_random_uuid(), now(), ?, ?::uuid, ?, ?::numeric, ?::numeric)""",
                organization, equipment, at(moment), hours, hours);
    }

    /** US-12.5: the setting switches operating time, for the machine whose readings cover the week. */
    @Test
    void operatingTimeComesFromTheMeterWhenTheOrganizationChoosesIt() throws Exception {
        lastWeek();
        // Midnight in Colombo at both ends of the week: 90 hours. The pump was read only once.
        read(press, "2026-10-25T18:30:00Z", "1000");
        read(press, "2026-11-01T18:30:00Z", "1090");
        read(pump, "2026-10-28T00:00:00Z", "500");
        report("/mtbf?" + LAST_WEEK)
                .andExpect(jsonPath("$.operatingTimeSource").value("SCHEDULED"))
                .andExpect(jsonPath("$.mtbfHours").value(321));

        jdbc.update("update organization_settings set meter_based_operating_time = true where organization_id = ?",
                organization);

        // 90 for the press, 168 - 3 - 2 for the pump.
        report("/mtbf?" + LAST_WEEK)
                .andExpect(jsonPath("$.operatingTimeSource").value("METER"))
                .andExpect(jsonPath("$.operatingHours").value(253))
                .andExpect(jsonPath("$.mtbfHours").value(253))
                .andExpect(jsonPath("$.equipment[0].equipment.assetCode").value("PRS-01"))
                .andExpect(jsonPath("$.equipment[0].mtbfHours").value(90))
                .andExpect(jsonPath("$.equipment[0].operatingTimeSource").value("METER"));
        report("/availability?" + LAST_WEEK + "&equipmentId=" + pump)
                .andExpect(jsonPath("$.operatingHours").value(163))
                .andExpect(jsonPath("$.equipment[0].operatingTimeSource").value("SCHEDULED"));
        report("/dashboard?" + LAST_WEEK)
                .andExpect(jsonPath("$.reliability.operatingTimeSource").value("METER"))
                .andExpect(jsonPath("$.reliability.mtbfHours").value(253));
    }

    @Test
    void openDowntimeCountsUpToNow() throws Exception {
        // Down since 11:30 in Colombo; now it is 13:30.
        breakdown(press, "2026-11-02T06:00:00Z", null);

        report("/downtime-cost?from=2026-11-02&to=2026-11-30")
                .andExpect(jsonPath("$.unplannedHours").value(2))
                .andExpect(jsonPath("$.trend", hasSize(1)));
        report("/mttr?from=2026-11-02&to=2026-11-30").andExpect(jsonPath("$.mttrHours").value(nullValue()));
    }

    @Test
    void maintenanceCostIsPartsPlusLabor() throws Exception {
        UserAccount storekeeper = testUsers.create(organization, "INVENTORY_MANAGER");
        String part = id(call(logIn(storekeeper), post("/api/v1/parts"), """
                {"partNumber":"BRG-1","name":"Bearing","unit":"EA","openingQuantity":10,"openingUnitCost":12.50}""")
                .andExpect(status().isCreated()));
        String order = id(call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Replace bearing","priority":"HIGH",\
                "assignment":{"leadTechnicianId":"%s"}}""".formatted(press, technicianAccount.getId()))
                .andExpect(status().isCreated()));
        act(order, "start", "");
        call(technician, post("/api/v1/work-orders/" + order + "/labor"), "{\"workDate\":\"2026-11-02\",\"hours\":2.5}")
                .andExpect(status().isOk());
        String line = id(call(technician, post("/api/v1/work-order-parts"), """
                {"workOrderId":"%s","partId":"%s","quantity":4,"reserve":true}""".formatted(order, part))
                .andExpect(status().isCreated()));
        partsAction(line, "issue", 4);
        partsAction(line, "return", 1);

        // 2.5 x 500 for labor and 3 x 12.50 for parts, already while the work goes on.
        report("/maintenance-cost/work-orders/" + order)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.laborCost").value(1250))
                .andExpect(jsonPath("$.partsCost").value(37.5))
                .andExpect(jsonPath("$.totalCost").value(1287.5))
                .andExpect(jsonPath("$.currency").value("LKR"));
        report("/maintenance-cost").andExpect(jsonPath("$.total.workOrders").value(0));

        act(order, "complete", "\"workNotes\":\"Replaced\",\"partsUsed\":\"3 bearings\",");
        clock.advance(Duration.ofMinutes(1));

        report("/maintenance-cost")
                .andExpect(jsonPath("$.laborRatePerHour").value(500))
                .andExpect(jsonPath("$.total.workOrders").value(1))
                .andExpect(jsonPath("$.total.laborHours").value(2.5))
                .andExpect(jsonPath("$.total.totalCost").value(1287.5))
                .andExpect(jsonPath("$.equipment", hasSize(1)))
                .andExpect(jsonPath("$.equipment[0].equipment.assetCode").value("PRS-01"))
                .andExpect(jsonPath("$.equipment[0].cost.partsCost").value(37.5));
        report("/maintenance-cost?equipmentId=" + pump).andExpect(jsonPath("$.equipment", hasSize(0)));
        report("/maintenance-cost?" + LAST_WEEK).andExpect(jsonPath("$.total.workOrders").value(0));
    }

    void act(String order, String action, String fields) throws Exception {
        Object version = JsonPath.read(body(call(manager, get("/api/v1/work-orders/" + order), null)), "$.version");
        call(technician, post("/api/v1/work-orders/" + order + "/" + action), "{%s\"version\":%s}"
                .formatted(fields, version)).andExpect(status().isOk());
    }

    void partsAction(String line, String action, int quantity) throws Exception {
        call(technician, post("/api/v1/work-order-parts/" + line + "/" + action), "{\"quantity\":" + quantity + "}")
                .andExpect(status().isOk());
    }

    /** A preventive order; {@code completedAt} empty while it is still open. */
    void preventive(String status, String due, String completedAt) {
        boolean done = completedAt != null;
        boolean cancelled = "CANCELLED".equals(status);
        jdbc.update("""
                insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                    equipment_id, status, priority, due_date, lead_technician_id, started_at, completed_at, work_notes,
                    parts_used, cancelled_at, cancellation_reason)
                values (?, now(), now(), ?, ?, 'Lubricate', 'PREVENTIVE', 'MANUAL', ?, ?, 'MEDIUM', ?, ?, ?, ?, ?, ?,
                    ?, ?)""",
                UUID.randomUUID(), organization, number++, UUID.fromString(pump), status, LocalDate.parse(due),
                done ? technicianAccount.getId() : null, at(completedAt), at(completedAt), done ? "Done" : null,
                done ? "None" : null, cancelled ? at("2026-10-27T04:30:00Z") : null, cancelled ? "Not needed" : null);
    }

    @Test
    void theDashboardShowsItAllAtOnce() throws Exception {
        lastWeek();
        preventive("OPEN", "2026-10-20", null);
        preventive("OPEN", "2026-10-28", null);
        preventive("OPEN", "2026-11-02", null);
        preventive("CANCELLED", "2026-10-28", null);
        // Until midnight in Colombo it is on time; half an hour later it is not.
        preventive("COMPLETED", "2026-10-29", "2026-10-29T18:00:00Z");
        preventive("COMPLETED", "2026-10-30", "2026-10-30T19:00:00Z");
        call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Fix leak","priority":"CRITICAL"}""".formatted(press))
                .andExpect(status().isCreated());
        String storekeeper = logIn(testUsers.create(organization, "INVENTORY_MANAGER"));
        for (String part : new String[] {"SEAL-1|1|5", "OIL-1|0|2", "BELT-1|9|2"}) {
            String[] fields = part.split("\\|");
            call(storekeeper, post("/api/v1/parts"), """
                    {"partNumber":"%s","name":"Part","unit":"EA","openingQuantity":%s,"openingUnitCost":1,\
                    "minimumStock":%s}""".formatted((Object[]) fields)).andExpect(status().isCreated());
        }

        report("/dashboard?" + LAST_WEEK)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openWorkOrders.total").value(4))
                .andExpect(jsonPath("$.openWorkOrders.byPriority[*].priority",
                        contains("CRITICAL", "HIGH", "MEDIUM", "LOW")))
                .andExpect(jsonPath("$.openWorkOrders.byPriority[*].count", contains(1, 0, 3, 0)))
                .andExpect(jsonPath("$.preventive.overdue").value(2))
                .andExpect(jsonPath("$.preventive.longestOverdue[*].dueDate", contains("2026-10-20", "2026-10-28")))
                .andExpect(jsonPath("$.preventive.longestOverdue[0].equipment.assetCode").value("PMP-01"))
                // Due last week: one open, one on time and one late.
                .andExpect(jsonPath("$.preventive.due").value(3))
                .andExpect(jsonPath("$.preventive.completedOnTime").value(1))
                .andExpect(jsonPath("$.preventive.compliancePercent").value(33.3))
                .andExpect(jsonPath("$.downtime.unplannedHours").value(12))
                .andExpect(jsonPath("$.downtime.downtimeCost").value(1700))
                .andExpect(jsonPath("$.downtime.trend", hasSize(7)))
                .andExpect(jsonPath("$.reliability.mttrHours").value(5))
                .andExpect(jsonPath("$.reliability.mtbfHours").value(321))
                .andExpect(jsonPath("$.reliability.availabilityPercent").value(96.4))
                .andExpect(jsonPath("$.maintenanceCost.workOrders").value(2))
                .andExpect(jsonPath("$.lowStock.parts").value(2))
                .andExpect(jsonPath("$.lowStock.outOfStock").value(1))
                .andExpect(jsonPath("$.lowStock.lowest[*].partNumber", contains("SEAL-1", "OIL-1")));
    }

    @Test
    void aNewFactoryHasADashboardWithoutNumbersToShow() throws Exception {
        String other = logIn(testUsers.create(UUID.randomUUID(), "FACTORY_MANAGER"));

        call(other, get(PATH + "/dashboard"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openWorkOrders.total").value(0))
                .andExpect(jsonPath("$.preventive.compliancePercent").value(nullValue()))
                .andExpect(jsonPath("$.reliability.mttrHours").value(nullValue()))
                .andExpect(jsonPath("$.reliability.mtbfHours").value(nullValue()))
                .andExpect(jsonPath("$.reliability.availabilityPercent").value(nullValue()))
                .andExpect(jsonPath("$.downtime.trend", hasSize(30)));
    }

    @Test
    void anotherOrganizationSeesNothingOfThisOne() throws Exception {
        lastWeek();
        String other = logIn(testUsers.create(UUID.randomUUID(), "MAINTENANCE_MANAGER"));

        call(other, get(PATH + "/downtime-cost?" + LAST_WEEK), null)
                .andExpect(jsonPath("$.unplannedHours").value(0))
                .andExpect(jsonPath("$.equipment", hasSize(0)));
        for (String report : new String[] {"downtime-cost", "mttr", "mtbf", "availability", "maintenance-cost"}) {
            call(other, get(PATH + "/" + report + "?equipmentId=" + press), null)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
    }

    @Test
    void onlyForPeopleWhoSeeReportsAndForPeriodsThatMakeSense() throws Exception {
        call(technician, get(PATH + "/dashboard"), null).andExpect(status().isForbidden());
        report("/dashboard?from=2026-11-02&to=2026-11-01")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_PERIOD"));
        report("/mtbf?from=yesterday").andExpect(status().isBadRequest());
    }
}
