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
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A breakdown from report to closed (US-06.3): the report's status follows its work order through the API, a serious
 * failure cannot close without its investigation, and the list finds reports by status, category and equipment.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class FailureReportLifecycleIT {

    static final String FAILURES = "/api/v1/failures";
    static final String ORDERS = "/api/v1/work-orders";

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
    String manager;
    UUID technicianId;
    String press;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        technicianId = testUsers.create(organization, "MAINTENANCE_TECHNICIAN").getId();
        manager = logIn(managerAccount);
        press = equipment();
    }

    String logIn(UserAccount user) throws Exception {
        return JsonPath.read(body(IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk())), "$.accessToken");
    }

    ResultActions call(MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, manager, request, body);
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    String equipment() throws Exception {
        return id(call(post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8))).andExpect(status().isCreated()));
    }

    /** A breakdown; the machine keeps running. */
    String report(String equipmentId, String category, int severity) throws Exception {
        return id(call(post(FAILURES), """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:45:00Z","symptoms":"Hydraulic leak",\
                "equipmentStopped":false,"category":"%s","severity":%d,"productionImpact":2,"safetyRisk":1}"""
                .formatted(equipmentId, category, severity)).andExpect(status().isCreated()));
    }

    String read(String reportId) throws Exception {
        return body(call(get(FAILURES + "/" + reportId), null).andExpect(status().isOk()));
    }

    String orderOf(String reportId) throws Exception {
        return JsonPath.read(read(reportId), "$.workOrder.id");
    }

    /** One step of the work order, a minute after the last, so the audit trail keeps them in order. */
    void act(String order, String action, String fields) throws Exception {
        clock.advance(Duration.ofMinutes(1));
        call(post(ORDERS + "/" + order + "/" + action), "{%s\"version\":%s}".formatted(fields,
                JsonPath.read(body(call(get(ORDERS + "/" + order), null)), "$.version").toString()))
                .andExpect(status().isOk());
    }

    void start(String order) throws Exception {
        act(order, "assign", "\"leadTechnicianId\":\"%s\",".formatted(technicianId));
        act(order, "start", "");
    }

    void complete(String order) throws Exception {
        call(post(ORDERS + "/" + order + "/labor"),
                "{\"technicianId\":\"%s\",\"workDate\":\"2026-11-02\",\"hours\":1}".formatted(technicianId))
                .andExpect(status().isOk());
        act(order, "complete", "\"workNotes\":\"Hose replaced\",\"partsUsed\":\"1 hose\",");
    }

    /** Listeners run after the change is committed, on another thread. */
    void awaitStatus(String reportId, String expected) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(JsonPath.<String>read(read(reportId), "$.status")).isEqualTo(expected));
    }

    List<String> statusChanges(String reportId) {
        return jdbc.queryForList("""
                select (changes -> 'status' ->> 'before') || ' > ' || (changes -> 'status' ->> 'after') from audit_log
                where entity_type = 'FAILURE_REPORT' and entity_id = ?::uuid and action = 'STATUS_CHANGED'
                order by created_at, id""", String.class, reportId);
    }

    @Test
    void theReportFollowsItsWorkOrderUntilItCloses() throws Exception {
        String report = report(press, "HYDRAULIC", 3);
        String order = orderOf(report);
        assertThat(JsonPath.<String>read(read(report), "$.status")).isEqualTo("REPORTED");
        assertThat(JsonPath.<String>read(read(report), "$.investigation")).isEqualTo("NOT_REQUIRED");

        start(order);
        awaitStatus(report, "IN_REPAIR");
        complete(order);
        awaitStatus(report, "RESOLVED");
        act(order, "reject", "\"reason\":\"Still leaking\",");
        awaitStatus(report, "IN_REPAIR");
        act(order, "complete", "\"workNotes\":\"Flange tightened\",\"partsUsed\":\"None\",");
        awaitStatus(report, "RESOLVED");
        act(order, "verify", "");
        awaitStatus(report, "CLOSED");

        // Every change is in the audit trail, by the person who moved the work order.
        assertThat(statusChanges(report)).containsExactly("REPORTED > IN_REPAIR", "IN_REPAIR > RESOLVED",
                "RESOLVED > IN_REPAIR", "IN_REPAIR > RESOLVED", "RESOLVED > CLOSED");
        assertThat(jdbc.queryForList("""
                select distinct actor_id from audit_log
                where entity_id = ?::uuid and action = 'STATUS_CHANGED'""", UUID.class, report))
                .containsExactly(managerAccount.getId());
    }

    @Test
    void aSeriousFailureStaysResolvedWhileItsInvestigationIsOpen() throws Exception {
        String report = report(press, "HYDRAULIC", 4);
        String order = orderOf(report);
        start(order);
        complete(order);
        act(order, "verify", "");

        awaitStatus(report, "RESOLVED");
        String resolved = read(report);
        assertThat(JsonPath.<String>read(resolved, "$.workOrder.status")).isEqualTo("CLOSED");
        assertThat(JsonPath.<String>read(resolved, "$.investigation")).isEqualTo("OPEN");

        // The manager finds it was less serious: no investigation is needed, so the report closes at once.
        call(put(FAILURES + "/" + report + "/assessment"),
                "{\"severity\":2,\"productionImpact\":2,\"safetyRisk\":1,\"version\":%s}"
                        .formatted(JsonPath.read(resolved, "$.version").toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.investigation").value("NOT_REQUIRED"))
                .andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    void cancellingTheRepairLeavesTheBreakdownReported() throws Exception {
        String report = report(press, "ELECTRICAL", 2);
        String order = orderOf(report);
        start(order);
        act(order, "hold", "\"reason\":\"WAITING_FOR_PARTS\",");
        awaitStatus(report, "IN_REPAIR");

        act(order, "cancel", "\"reason\":\"Machine is being replaced\",");

        awaitStatus(report, "REPORTED");
    }

    @Test
    void theListFiltersByStatusCategoryAndEquipment() throws Exception {
        String inRepair = report(press, "HYDRAULIC", 2);
        String reported = report(press, "ELECTRICAL", 2);
        String elsewhere = report(equipment(), "ELECTRICAL", 2);
        start(orderOf(inRepair));
        awaitStatus(inRepair, "IN_REPAIR");

        assertThat(found("?status=IN_REPAIR")).containsExactly(inRepair);
        assertThat(found("?status=REPORTED")).containsExactlyInAnyOrder(reported, elsewhere);
        assertThat(found("?status=REPORTED&status=IN_REPAIR")).hasSize(3);
        assertThat(found("?category=ELECTRICAL&equipmentId=" + press)).containsExactly(reported);
        assertThat(found("")).hasSize(3);
        call(get(FAILURES + "?status=BROKEN"), null).andExpect(status().isBadRequest());
    }

    List<String> found(String query) throws Exception {
        return JsonPath.read(body(call(get(FAILURES + query), null).andExpect(status().isOk())), "$.content[*].id");
    }
}
