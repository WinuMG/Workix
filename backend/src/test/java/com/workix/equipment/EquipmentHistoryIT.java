package com.workix.equipment;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.organization.OrganizationTestSupport;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The history of a machine through the API (US-04.2, sub-task 04.2.3): work orders, breakdowns and downtime in time
 * order, still there after the machine is retired, limited to what each role may read. Times are around
 * {@link IdentityTestSupport#T0}, 2026-11-02 08:00 UTC.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class EquipmentHistoryIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    UUID organization;
    UUID technician;
    String manager;
    String press;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        technician = testUsers.create(organization, "MAINTENANCE_TECHNICIAN").getId();
        manager = logIn(organization, "MAINTENANCE_MANAGER");
        press = equipment();
    }

    String logIn(UUID organizationId, String role) throws Exception {
        return JsonPath.read(body(IdentityTestSupport.login(mvc, testUsers.create(organizationId, role).getEmail(),
                IdentityTestSupport.PASSWORD).andExpect(status().isOk())), "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    String equipment() throws Exception {
        return id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8))).andExpect(status().isCreated()));
    }

    static String historyOf(String equipmentId) {
        return "/api/v1/equipment/" + equipmentId + "/history";
    }

    String history(String token, String query) throws Exception {
        return body(call(token, get(historyOf(press) + query), null).andExpect(status().isOk()));
    }

    List<String> kinds(String token) throws Exception {
        return JsonPath.read(history(token, ""), "$.content[*].kind");
    }

    /** Planned downtime yesterday, then a breakdown at 07:45 today that stopped the press. */
    String downtimeYesterdayAndABreakdownToday() throws Exception {
        call(manager, post("/api/v1/downtime"), """
                {"equipmentId":"%s","startedAt":"2026-11-01T06:00:00Z","endedAt":"2026-11-01T07:30:00Z",\
                "reason":"PLANNED_MAINTENANCE","productionImpact":"STOPPED","notes":"Oil change"}""".formatted(press))
                .andExpect(status().isCreated());
        String report = body(call(manager, post("/api/v1/failures"), """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:45:00Z","symptoms":"Hydraulic leak",\
                "equipmentStopped":true,"category":"HYDRAULIC","severity":3,"productionImpact":4,"safetyRisk":2}"""
                .formatted(press)).andExpect(status().isCreated()));
        // The breakdown opens its downtime after it is saved.
        await().atMost(Duration.ofSeconds(15)).until(() -> kinds(manager).size() == 4);
        return report;
    }

    @Test
    void showsWorkOrdersBreakdownsAndDowntimeInTimeOrder() throws Exception {
        String report = downtimeYesterdayAndABreakdownToday();
        // Another machine's records stay out.
        call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Elsewhere","priority":"LOW"}"""
                .formatted(equipment())).andExpect(status().isCreated());

        call(manager, get(historyOf(press)), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.content[0].kind").value("WORK_ORDER"))
                .andExpect(jsonPath("$.content[0].reference").value("WO-000001"))
                .andExpect(jsonPath("$.content[0].category").value("CORRECTIVE"))
                .andExpect(jsonPath("$.content[0].status").value("OPEN"))
                .andExpect(jsonPath("$.content[0].at").value("2026-11-02T08:00:00Z"))
                .andExpect(jsonPath("$.content[1].kind").value("DOWNTIME"))
                .andExpect(jsonPath("$.content[1].category").value("BREAKDOWN"))
                .andExpect(jsonPath("$.content[1].status").value("OPEN"))
                .andExpect(jsonPath("$.content[1].at").value("2026-11-02T07:45:00Z"))
                .andExpect(jsonPath("$.content[2].kind").value("BREAKDOWN"))
                .andExpect(jsonPath("$.content[2].id").value(JsonPath.<String>read(report, "$.id")))
                .andExpect(jsonPath("$.content[2].reference").value("FR-000001"))
                .andExpect(jsonPath("$.content[2].title").value("Hydraulic leak"))
                .andExpect(jsonPath("$.content[2].category").value("HYDRAULIC"))
                .andExpect(jsonPath("$.content[3].title").value("Oil change"))
                .andExpect(jsonPath("$.content[3].status").value("CLOSED"))
                .andExpect(jsonPath("$.content[3].until").value("2026-11-01T07:30:00Z"));
    }

    @Test
    void aWorkOrderMovesToTheTimeItsWorkStarted() throws Exception {
        String order = JsonPath.read(downtimeYesterdayAndABreakdownToday(), "$.workOrder.id");
        clock.advance(Duration.ofMinutes(10));
        act(order, "assign", "\"leadTechnicianId\":\"%s\",".formatted(technician));
        act(order, "start", "");

        String first = history(manager, "?kind=WORK_ORDER");

        assertThat(JsonPath.<String>read(first, "$.content[0].at")).isEqualTo("2026-11-02T08:10:00Z");
        assertThat(JsonPath.<String>read(first, "$.content[0].status")).isEqualTo("IN_PROGRESS");
        assertThat(JsonPath.<String>read(first, "$.content[0].until")).isNull();
    }

    void act(String order, String action, String fields) throws Exception {
        String path = "/api/v1/work-orders/" + order;
        call(manager, post(path + "/" + action), "{%s\"version\":%s}".formatted(fields,
                JsonPath.read(body(call(manager, get(path), null)), "$.version").toString()))
                .andExpect(status().isOk());
    }

    @Test
    void staysVisibleAfterTheEquipmentIsRetired() throws Exception {
        String order = JsonPath.read(downtimeYesterdayAndABreakdownToday(), "$.workOrder.id");
        act(order, "cancel", "\"reason\":\"Press is replaced\",");
        String before = history(manager, "");
        String version = JsonPath.read(body(call(manager, get("/api/v1/equipment/" + press), null)), "$.version")
                .toString();
        call(manager, post("/api/v1/equipment/" + press + "/retire"),
                "{\"reason\":\"Replaced\",\"version\":%s}".formatted(version))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RETIRED"));

        assertThat(history(manager, "")).isEqualTo(before);
        assertThat(kinds(manager)).hasSize(4);
    }

    @Test
    void pagesAndFiltersTheMergedList() throws Exception {
        downtimeYesterdayAndABreakdownToday();
        List<String> all = JsonPath.read(history(manager, ""), "$.content[*].id");

        String second = history(manager, "?page=1&size=3");
        assertThat(JsonPath.<List<String>>read(second, "$.content[*].id")).isEqualTo(all.subList(3, 4));
        assertThat(JsonPath.<Integer>read(second, "$.totalPages")).isEqualTo(2);
        assertThat(JsonPath.<List<String>>read(history(manager, "?kind=DOWNTIME&kind=BREAKDOWN"),
                "$.content[*].id")).isEqualTo(all.subList(1, 4));
        call(manager, get(historyOf(press) + "?kind=RUMOUR"), null).andExpect(status().isBadRequest());
    }

    @Test
    void eachRoleSeesWhatItMayReadElsewhere() throws Exception {
        downtimeYesterdayAndABreakdownToday();

        assertThat(kinds(logIn(organization, "MAINTENANCE_TECHNICIAN")))
                .containsExactly("WORK_ORDER", "DOWNTIME", "BREAKDOWN", "DOWNTIME");
        assertThat(kinds(logIn(organization, "FACTORY_MANAGER"))).containsExactly("DOWNTIME", "BREAKDOWN", "DOWNTIME");
        assertThat(kinds(logIn(organization, "PRODUCTION_SUPERVISOR"))).containsExactly("DOWNTIME", "DOWNTIME");
        assertThat(kinds(logIn(organization, "SYSTEM_ADMIN"))).isEmpty();
        call(logIn(organization, "INVENTORY_MANAGER"), get(historyOf(press)), null).andExpect(status().isForbidden());
    }

    @Test
    void anotherOrganizationCannotReadIt() throws Exception {
        downtimeYesterdayAndABreakdownToday();

        call(logIn(UUID.randomUUID(), "MAINTENANCE_MANAGER"), get(historyOf(press)), null)
                .andExpect(status().isNotFound());
    }
}
