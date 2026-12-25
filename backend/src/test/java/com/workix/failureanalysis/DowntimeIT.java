package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Downtime events from start to finish (US-06.2): a breakdown that stops the equipment opens downtime, people record,
 * close, split and correct events, periods never overlap, and the equipment status follows. Times are around
 * {@link IdentityTestSupport#T0}, 2026-11-02 08:00 UTC.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class DowntimeIT {

    static final String PATH = "/api/v1/downtime";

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
    UserAccount supervisorAccount;
    UserAccount technicianAccount;
    UserAccount storekeeperAccount;
    String manager;
    String supervisor;
    String technician;
    String storekeeper;
    String press;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        supervisorAccount = testUsers.create(organization, "PRODUCTION_SUPERVISOR");
        technicianAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        storekeeperAccount = testUsers.create(organization, "INVENTORY_MANAGER");
        logInEveryone();
        press = equipment();
    }

    void logInEveryone() throws Exception {
        manager = logIn(managerAccount);
        supervisor = logIn(supervisorAccount);
        technician = logIn(technicianAccount);
        storekeeper = logIn(storekeeperAccount);
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    String equipment() throws Exception {
        return id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8))).andExpect(status().isCreated()));
    }

    String equipmentStatus(String equipmentId) throws Exception {
        return JsonPath.read(body(call(manager, get("/api/v1/equipment/" + equipmentId), null)), "$.status");
    }

    String reportBreakdown(String equipmentId, boolean stopped) throws Exception {
        return body(call(supervisor, post("/api/v1/failures"), """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:45:00Z","symptoms":"Hydraulic leak",\
                "equipmentStopped":%s,"category":"HYDRAULIC","severity":3,"productionImpact":4,"safetyRisk":2}"""
                .formatted(equipmentId, stopped)).andExpect(status().isCreated()));
    }

    ResultActions record(String token, String equipmentId, String startedAt, String endedAt, String extra)
            throws Exception {
        return call(token, post(PATH), """
                {"equipmentId":"%s","startedAt":"%s","endedAt":%s,"reason":"BREAKDOWN",\
                "productionImpact":"STOPPED"%s}""".formatted(equipmentId, startedAt,
                endedAt == null ? "null" : "\"" + endedAt + "\"", extra.isEmpty() ? "" : "," + extra));
    }

    String recorded(String startedAt, String endedAt) throws Exception {
        return id(record(manager, press, startedAt, endedAt, "").andExpect(status().isCreated()));
    }

    String read(String id) throws Exception {
        return body(call(manager, get(PATH + "/" + id), null).andExpect(status().isOk()));
    }

    long version(String id) throws Exception {
        return ((Number) JsonPath.read(read(id), "$.version")).longValue();
    }

    List<String> eventsOf(String equipmentId) throws Exception {
        return JsonPath.read(body(call(manager, get(PATH + "?equipmentId=" + equipmentId + "&sort=startedAt,asc"),
                null).andExpect(status().isOk())), "$.content[*].id");
    }

    @Test
    void aBreakdownThatStopsTheEquipmentOpensDowntime() throws Exception {
        String report = reportBreakdown(press, true);

        await().atMost(Duration.ofSeconds(15)).until(() -> eventsOf(press).size() == 1);
        String event = read(eventsOf(press).getFirst());
        assertThat(JsonPath.<Boolean>read(event, "$.open")).isTrue();
        assertThat(JsonPath.<String>read(event, "$.startedAt")).isEqualTo("2026-11-02T07:45:00Z");
        assertThat(JsonPath.<String>read(event, "$.reason")).isEqualTo("BREAKDOWN");
        assertThat(JsonPath.<Boolean>read(event, "$.planned")).isFalse();
        // Production impact rating 4 ("one line stopped").
        assertThat(JsonPath.<String>read(event, "$.productionImpact")).isEqualTo("STOPPED");
        assertThat(JsonPath.<String>read(event, "$.source")).isEqualTo("BREAKDOWN");
        assertThat(JsonPath.<String>read(event, "$.failureReport.id")).isEqualTo(JsonPath.read(report, "$.id"));
        assertThat(JsonPath.<String>read(event, "$.failureReport.numberLabel")).isEqualTo("FR-000001");
        assertThat(JsonPath.<String>read(event, "$.workOrder.id"))
                .isEqualTo(JsonPath.read(report, "$.workOrder.id"));
        assertThat(JsonPath.<Integer>read(event, "$.durationMinutes")).isEqualTo(15);
        assertThat(equipmentStatus(press)).isEqualTo("STOPPED");
    }

    @Test
    void aBreakdownOnEquipmentThatIsAlreadyDownContinuesTheOpenEvent() throws Exception {
        String open = recorded("2026-11-02T07:00:00Z", null);
        String report = reportBreakdown(press, true);

        await().atMost(Duration.ofSeconds(15)).until(() -> JsonPath.read(read(open), "$.failureReport") != null);
        assertThat(eventsOf(press)).containsExactly(open);
        assertThat(JsonPath.<String>read(read(open), "$.failureReport.id")).isEqualTo(JsonPath.read(report, "$.id"));
    }

    @Test
    void completingTheRepairEndsItsDowntimeAndTheEquipmentRunsAgain() throws Exception {
        String report = reportBreakdown(press, true);
        String order = JsonPath.read(report, "$.workOrder.id");
        await().atMost(Duration.ofSeconds(15)).until(() -> eventsOf(press).size() == 1);
        String downtime = eventsOf(press).getFirst();

        String workOrders = "/api/v1/work-orders/" + order;
        call(manager, post(workOrders + "/assign"), """
                {"leadTechnicianId":"%s","version":%d}""".formatted(technicianAccount.getId(), workOrderVersion(order)))
                .andExpect(status().isOk());
        call(technician, post(workOrders + "/start"), "{\"version\":%d}".formatted(workOrderVersion(order)))
                .andExpect(status().isOk());
        assertThat(equipmentStatus(press)).isEqualTo("UNDER_MAINTENANCE");
        call(technician, post(workOrders + "/labor"), "{\"workDate\":\"2026-11-02\",\"hours\":1.5}")
                .andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(90));
        logInEveryone();
        call(technician, post(workOrders + "/complete"), """
                {"workNotes":"Hose replaced","partsUsed":"1 hose","version":%d}""".formatted(workOrderVersion(order)))
                .andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(15)).until(() -> !JsonPath.<Boolean>read(read(downtime), "$.open"));
        String closed = read(downtime);
        assertThat(JsonPath.<String>read(closed, "$.endedAt")).isEqualTo("2026-11-02T09:30:00Z");
        assertThat(JsonPath.<Integer>read(closed, "$.durationMinutes")).isEqualTo(105);
        assertThat(JsonPath.<String>read(closed, "$.closedBy.id")).isEqualTo(technicianAccount.getId().toString());
        assertThat(equipmentStatus(press)).isEqualTo("RUNNING");
    }

    long workOrderVersion(String order) throws Exception {
        return ((Number) JsonPath.read(body(call(manager, get("/api/v1/work-orders/" + order), null)), "$.version"))
                .longValue();
    }

    @Test
    void recordingAndClosingDowntimeStopsAndRestartsTheEquipment() throws Exception {
        String id = id(record(supervisor, press, "2026-11-02T07:00:00Z", null,
                "\"lostProduction\":40,\"notes\":\"Line 2 idle\"")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.open").value(true))
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.durationMinutes").value(60))
                .andExpect(jsonPath("$.openedBy.id").value(supervisorAccount.getId().toString())));
        assertThat(equipmentStatus(press)).isEqualTo("STOPPED");

        call(manager, post(PATH + "/" + id + "/close"), """
                {"endedAt":"2026-11-02T07:50:00Z","productionImpact":"REDUCED","version":%d}"""
                .formatted(version(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open").value(false))
                .andExpect(jsonPath("$.endedAt").value("2026-11-02T07:50:00Z"))
                .andExpect(jsonPath("$.durationMinutes").value(50))
                .andExpect(jsonPath("$.productionImpact").value("REDUCED"))
                .andExpect(jsonPath("$.lostProduction").value(40))
                .andExpect(jsonPath("$.notes").value("Line 2 idle"))
                .andExpect(jsonPath("$.closedBy.id").value(managerAccount.getId().toString()));
        assertThat(equipmentStatus(press)).isEqualTo("RUNNING");

        call(manager, post(PATH + "/" + id + "/close"), "{\"version\":%d}".formatted(version(id)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
    }

    @Test
    void closedHistoricDowntimeLeavesTheEquipmentRunning() throws Exception {
        recorded("2026-11-02T05:00:00Z", "2026-11-02T06:00:00Z");
        assertThat(equipmentStatus(press)).isEqualTo("RUNNING");
    }

    @Test
    void periodsOfOneMachineNeverOverlap() throws Exception {
        recorded("2026-11-02T06:00:00Z", "2026-11-02T07:00:00Z");

        record(manager, press, "2026-11-02T06:30:00Z", "2026-11-02T07:30:00Z", "")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DOWNTIME_OVERLAP"))
                .andExpect(jsonPath("$.detail").value(containsString(
                        "It would overlap the downtime from 2026-11-02 06:00 UTC to 2026-11-02 07:00 UTC.")));
        // Touching is not overlapping: one period ends where the next begins.
        recorded("2026-11-02T07:00:00Z", "2026-11-02T07:30:00Z");
        recorded("2026-11-02T07:30:00Z", null);
        record(manager, press, "2026-11-02T07:45:00Z", null, "")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DOWNTIME_OVERLAP"))
                .andExpect(jsonPath("$.detail").value(containsString("which is still open")));
        // Other equipment is not affected.
        record(manager, equipment(), "2026-11-02T06:30:00Z", null, "").andExpect(status().isCreated());
    }

    @Test
    void theDatabaseItselfRejectsOverlappingPeriods() throws Exception {
        recorded("2026-11-02T06:00:00Z", "2026-11-02T07:00:00Z");

        assertThatThrownBy(() -> jdbc.update("""
                insert into downtime_event (id, created_at, updated_at, organization_id, equipment_id, started_at,
                                            ended_at, reason, production_impact, source)
                values (gen_random_uuid(), now(), now(), ?, ?::uuid, '2026-11-02T06:59:00Z', '2026-11-02T07:10:00Z',
                        'BREAKDOWN', 'STOPPED', 'MANUAL')""", organization, press))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ex_downtime_event_no_overlap");
        assertThatThrownBy(() -> jdbc.update("""
                insert into downtime_event (id, created_at, updated_at, organization_id, equipment_id, started_at,
                                            ended_at, reason, production_impact, source)
                values (gen_random_uuid(), now(), now(), ?, ?::uuid, '2026-11-02T07:10:00Z', '2026-11-02T07:00:00Z',
                        'BREAKDOWN', 'STOPPED', 'MANUAL')""", organization, press))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_downtime_event_period");
    }

    @Test
    void splittingAnEventLeavesNoGapAndNoOverlap() throws Exception {
        String id = recorded("2026-11-02T06:00:00Z", null);

        String split = body(call(manager, post(PATH + "/" + id + "/split"), """
                {"at":"2026-11-02T07:00:00Z","reason":"WAITING_FOR_PARTS","productionImpact":"STOPPED",\
                "notes":"Seal kit on order","version":%d}""".formatted(version(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first.id").value(id))
                .andExpect(jsonPath("$.first.reason").value("BREAKDOWN"))
                .andExpect(jsonPath("$.first.endedAt").value("2026-11-02T07:00:00Z"))
                .andExpect(jsonPath("$.first.open").value(false))
                .andExpect(jsonPath("$.second.startedAt").value("2026-11-02T07:00:00Z"))
                .andExpect(jsonPath("$.second.reason").value("WAITING_FOR_PARTS"))
                .andExpect(jsonPath("$.second.source").value("SPLIT"))
                .andExpect(jsonPath("$.second.open").value(true)));
        assertThat(eventsOf(press)).containsExactly(id, JsonPath.<String>read(split, "$.second.id"));
        assertThat(equipmentStatus(press)).isEqualTo("STOPPED");

        call(manager, post(PATH + "/" + id + "/split"), """
                {"at":"2026-11-02T06:30:00Z","reason":"OTHER","productionImpact":"NONE","notes":"x","version":0}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        call(manager, post(PATH + "/" + id + "/split"), """
                {"at":"2026-11-02T07:00:00Z","reason":"BREAKDOWN","productionImpact":"NONE","version":%d}"""
                .formatted(version(id)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SPLIT_OUTSIDE_PERIOD"));
    }

    @Test
    void theReasonImpactAndLinksAreRecordedOnEachEvent() throws Exception {
        String report = reportBreakdown(equipment(), false);
        String id = recorded("2026-11-02T06:00:00Z", "2026-11-02T07:00:00Z");
        String own = reportBreakdown(press, false);
        String change = """
                {"startedAt":"2026-11-02T06:10:00Z","endedAt":"2026-11-02T07:20:00Z","reason":"%s",\
                "productionImpact":"REDUCED","lostProduction":12.5,"notes":%s,"failureReportId":"%s","version":%d}""";

        call(manager, put(PATH + "/" + id), change.formatted("BREAKDOWN", "null", JsonPath.read(report, "$.id"),
                version(id)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("LINK_TO_OTHER_EQUIPMENT"));
        call(manager, put(PATH + "/" + id), change.formatted("OTHER", "null", JsonPath.read(own, "$.id"),
                version(id)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DOWNTIME_NOTE_REQUIRED"));
        call(manager, put(PATH + "/" + id), change.formatted("QUALITY_ISSUE", "\"Scrap run\"",
                JsonPath.read(own, "$.id"), version(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startedAt").value("2026-11-02T06:10:00Z"))
                .andExpect(jsonPath("$.endedAt").value("2026-11-02T07:20:00Z"))
                .andExpect(jsonPath("$.reason").value("QUALITY_ISSUE"))
                .andExpect(jsonPath("$.productionImpact").value("REDUCED"))
                .andExpect(jsonPath("$.lostProduction").value(12.5))
                .andExpect(jsonPath("$.failureReport.numberLabel").value("FR-000002"))
                // The report's corrective order comes along.
                .andExpect(jsonPath("$.workOrder.id").value(JsonPath.<String>read(own, "$.workOrder.id")));

        // Linking a breakdown's work order brings its report along.
        record(manager, press, "2026-11-02T05:00:00Z", "2026-11-02T05:30:00Z",
                "\"workOrderId\":\"%s\"".formatted(JsonPath.<String>read(own, "$.workOrder.id")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.failureReport.id").value(JsonPath.<String>read(own, "$.id")));

        call(manager, put(PATH + "/" + id), """
                {"startedAt":"2026-11-02T06:10:00Z","endedAt":"2026-11-02T08:30:00Z","reason":"BREAKDOWN",\
                "productionImpact":"STOPPED","version":%d}""".formatted(version(id)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DOWNTIME_TIME_IN_FUTURE"));
    }

    @Test
    void theListFindsOpenEventsReasonsAndPeriods() throws Exception {
        recorded("2026-11-02T04:00:00Z", "2026-11-02T05:00:00Z");
        String open = recorded("2026-11-02T06:00:00Z", null);

        call(manager, get(PATH + "?open=true&equipmentId=" + press), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(open));
        call(manager, get(PATH + "?from=2026-11-02T04:30:00Z&to=2026-11-02T05:30:00Z&equipmentId=" + press), null)
                .andExpect(jsonPath("$.totalElements").value(1));
        call(manager, get(PATH + "?reason=WAITING_FOR_PARTS&equipmentId=" + press), null)
                .andExpect(jsonPath("$.totalElements").value(0));
        // Latest first by default.
        call(manager, get(PATH + "?equipmentId=" + press), null)
                .andExpect(jsonPath("$.content[0].id").value(open));
    }

    @Test
    void whoMayDoWhat() throws Exception {
        String id = recorded("2026-11-02T06:00:00Z", "2026-11-02T07:00:00Z");

        call(technician, get(PATH + "/" + id), null).andExpect(status().isOk());
        record(technician, press, "2026-11-02T07:00:00Z", null, "").andExpect(status().isForbidden());
        call(storekeeper, get(PATH), null).andExpect(status().isForbidden());
        record(manager, press, "2026-11-02T09:00:00Z", null, "")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DOWNTIME_TIME_IN_FUTURE"));
        record(manager, UUID.randomUUID().toString(), "2026-11-02T07:00:00Z", null, "")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_EQUIPMENT"));
    }
}
