package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What the investigation tests (US-10.1 to US-10.4) share: an organization with a maintenance manager, a factory
 * manager, two technicians and a production supervisor, a press, and calls to the breakdown, work order,
 * investigation and action APIs. Times are around {@link IdentityTestSupport#T0}, 2026-11-02 08:00 UTC; test
 * organizations have no settings, so the defaults apply (repeat failure: 3 within 30 days).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
abstract class InvestigationApiTest {

    static final String FAILURES = "/api/v1/failures";
    static final String ORDERS = "/api/v1/work-orders";
    static final String INVESTIGATIONS = "/api/v1/investigations";
    static final String ACTIONS = "/api/v1/capa-actions";
    /** Due dates after the test clock's today. */
    static final String NEXT_WEEK = "2026-11-09";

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
    UserAccount factoryManagerAccount;
    UserAccount raviAccount;
    UserAccount nimalAccount;
    UserAccount supervisorAccount;
    String manager;
    String factoryManager;
    String ravi;
    String nimal;
    String supervisor;
    String press;

    @BeforeEach
    void setUpOrganization() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        factoryManagerAccount = testUsers.create(organization, "FACTORY_MANAGER");
        raviAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        nimalAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        supervisorAccount = testUsers.create(organization, "PRODUCTION_SUPERVISOR");
        logInEveryone();
        press = equipment();
    }

    void logInEveryone() throws Exception {
        manager = logIn(managerAccount);
        factoryManager = logIn(factoryManagerAccount);
        ravi = logIn(raviAccount);
        nimal = logIn(nimalAccount);
        supervisor = logIn(supervisorAccount);
    }

    /** Moves time on; access tokens last 15 minutes, so everyone logs in again. */
    void advance(Duration duration) throws Exception {
        clock.advance(duration);
        logInEveryone();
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

    String equipment() throws Exception {
        return id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase()))
                .andExpect(status().isCreated()));
    }

    /** A breakdown that failed at {@code failedAt}; the machine keeps running. */
    String report(String equipmentId, String category, int severity, String failedAt) throws Exception {
        return id(call(manager, post(FAILURES), """
                {"equipmentId":"%s","failedAt":"%s","symptoms":"Hydraulic leak","equipmentStopped":false,\
                "category":"%s","severity":%d,"productionImpact":2,"safetyRisk":1}"""
                .formatted(equipmentId, failedAt, category, severity)).andExpect(status().isCreated()));
    }

    /** A serious breakdown (severity 4): an investigation opens with it. */
    String seriousReport() throws Exception {
        return report(press, "HYDRAULIC", 4, "2026-11-02T07:45:00Z");
    }

    String readReport(String reportId) throws Exception {
        return body(call(manager, get(FAILURES + "/" + reportId), null).andExpect(status().isOk()));
    }

    /** The investigation covering a report. */
    String investigationOf(String reportId) throws Exception {
        return JsonPath.read(readReport(reportId), "$.investigationRef.id");
    }

    String read(String investigationId) throws Exception {
        return body(call(manager, get(INVESTIGATIONS + "/" + investigationId), null).andExpect(status().isOk()));
    }

    long version(String investigationId) throws Exception {
        return ((Number) JsonPath.read(read(investigationId), "$.version")).longValue();
    }

    ResultActions assign(String investigationId, UserAccount investigator, String dueDate) throws Exception {
        return call(manager, put(INVESTIGATIONS + "/" + investigationId + "/assignment"), """
                {"investigatorId":"%s","dueDate":"%s","version":%d}"""
                .formatted(investigator.getId(), dueDate, version(investigationId)));
    }

    ResultActions saveWhys(String token, String investigationId, Integer rootCauseIndex, String... answers)
            throws Exception {
        StringBuilder steps = new StringBuilder();
        for (int i = 0; i < answers.length; i++) {
            steps.append(i == 0 ? "" : ",").append("{\"question\":\"Why %d?\",\"answer\":\"%s\"}"
                    .formatted(i + 1, answers[i]));
        }
        return call(token, put(INVESTIGATIONS + "/" + investigationId + "/whys"),
                "{\"steps\":[%s],\"rootCauseIndex\":%s,\"version\":%d}".formatted(steps, rootCauseIndex,
                        version(investigationId)));
    }

    /** A corrective action owned by {@code owner}, due at the end of the year (after any clock advance). */
    String action(String token, String investigationId, UserAccount owner) throws Exception {
        return id(call(token, post(ACTIONS), """
                {"investigationId":"%s","type":"CORRECTIVE","description":"Replace the seal","ownerId":"%s",\
                "dueDate":"2026-12-31"}""".formatted(investigationId, owner.getId()))
                .andExpect(status().isCreated()));
    }

    String readAction(String actionId) throws Exception {
        return body(call(manager, get(ACTIONS + "/" + actionId), null).andExpect(status().isOk()));
    }

    ResultActions actOnAction(String token, String actionId, String action, String fields) throws Exception {
        return call(token, post(ACTIONS + "/" + actionId + "/" + action), "{%s\"version\":%s}".formatted(fields,
                JsonPath.read(readAction(actionId), "$.version").toString()));
    }

    ResultActions complete(String token, String investigationId) throws Exception {
        return call(token, post(INVESTIGATIONS + "/" + investigationId + "/complete"),
                "{\"rootCauseCategory\":\"MACHINE\",\"version\":%d}".formatted(version(investigationId)));
    }

    /** Root cause marked, one action done, completed: everything a complete investigation needs. */
    void completeFully(String investigationId) throws Exception {
        saveWhys(manager, investigationId, 1, "Seal leaked", "Seal was worn").andExpect(status().isOk());
        String action = action(manager, investigationId, managerAccount);
        actOnAction(manager, action, "done", "").andExpect(status().isOk());
        complete(manager, investigationId).andExpect(status().isOk());
    }

    /** One step of a work order, a minute after the last. */
    void actOnOrder(String order, String action, String fields) throws Exception {
        clock.advance(Duration.ofMinutes(1));
        call(manager, post(ORDERS + "/" + order + "/" + action), "{%s\"version\":%s}".formatted(fields,
                JsonPath.read(body(call(manager, get(ORDERS + "/" + order), null)), "$.version").toString()))
                .andExpect(status().isOk());
    }

    /** Repairs the breakdown and closes its work order: assigned, started, hours, completed, verified. */
    void closeWorkOrderOf(String reportId) throws Exception {
        String order = JsonPath.read(readReport(reportId), "$.workOrder.id");
        actOnOrder(order, "assign", "\"leadTechnicianId\":\"%s\",".formatted(raviAccount.getId()));
        actOnOrder(order, "start", "");
        call(manager, post(ORDERS + "/" + order + "/labor"),
                "{\"technicianId\":\"%s\",\"workDate\":\"2026-11-02\",\"hours\":1}".formatted(raviAccount.getId()))
                .andExpect(status().isOk());
        actOnOrder(order, "complete", "\"workNotes\":\"Seal replaced\",\"partsUsed\":\"1 seal\",");
        actOnOrder(order, "verify", "");
    }

    /** The report status follows the work order after the change is committed, on another thread. */
    void awaitReportStatus(String reportId, String expected) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(JsonPath.<String>read(readReport(reportId), "$.status")).isEqualTo(expected));
    }

    List<String> listedIds(String token, String query) throws Exception {
        return JsonPath.read(body(call(token, get(INVESTIGATIONS + query), null).andExpect(status().isOk())),
                "$.content[*].id");
    }
}
