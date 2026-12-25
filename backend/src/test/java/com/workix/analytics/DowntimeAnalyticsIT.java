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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The downtime report over the API and a real database (US-12.6): downtime recorded the normal way comes back with the
 * figures worked out by hand below, and nobody else's downtime is in it. The factory is in Colombo (UTC+5:30), so its
 * November starts at 2026-10-31 18:30 UTC. Now is {@link IdentityTestSupport#T0}, 2026-11-02 08:00 UTC.
 * <pre>
 * Press  100/h (its own)         breakdown report 07:45 UTC, still open   November 0.25 h unplanned     25
 * Press                          planned maintenance                      October  3 h planned           0
 * Mixer   60/h (its department)  breakdown without a report               October  1 h, November 3 h   240
 * </pre>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class DowntimeAnalyticsIT {

    static final String PATH = "/api/v1/analytics/downtime";

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    Registered factory;
    String manager;
    String supervisor;
    String production;
    String press;
    String mixer;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        factory = OrganizationTestSupport.registerAndLogIn(mvc);
        manager = logIn(testUsers.create(factory.organizationId(), "MAINTENANCE_MANAGER"));
        supervisor = logIn(testUsers.create(factory.organizationId(), "PRODUCTION_SUPERVISOR"));
        production = department(factory, "Production", "null");
        press = equipment(manager, "PRS-01", "\"departmentId\":\"%s\",\"downtimeCostPerHour\":100"
                .formatted(production));
        mixer = equipment(manager, "MIX-01", "\"departmentId\":\"%s\""
                .formatted(department(factory, "Mixing", "60")));

        record(manager, press, "2026-10-05T04:00:00Z", "2026-10-05T07:00:00Z", "PLANNED_MAINTENANCE");
        record(manager, mixer, "2026-10-31T17:30:00Z", "2026-10-31T21:30:00Z", "BREAKDOWN");
        reportBreakdownThatStops(press);
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String department(Registered organization, String name, String costPerHour) throws Exception {
        return id(call(organization.token(), post("/api/v1/departments"),
                "{\"name\":\"%s\",\"downtimeCostPerHour\":%s}".formatted(name, costPerHour))
                .andExpect(status().isCreated()));
    }

    String equipment(String token, String assetCode, String extra) throws Exception {
        return id(call(token, post("/api/v1/equipment"), """
                {"assetCode":"%s","name":"Machine %s","criticality":"HIGH",%s}"""
                .formatted(assetCode, assetCode, extra)).andExpect(status().isCreated()));
    }

    void record(String token, String equipmentId, String startedAt, String endedAt, String reason) throws Exception {
        call(token, post("/api/v1/downtime"), """
                {"equipmentId":"%s","startedAt":"%s","endedAt":"%s","reason":"%s","productionImpact":"STOPPED"}"""
                .formatted(equipmentId, startedAt, endedAt, reason)).andExpect(status().isCreated());
    }

    /** The breakdown report opens the downtime event in the background. */
    void reportBreakdownThatStops(String equipmentId) throws Exception {
        call(supervisor, post("/api/v1/failures"), """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:45:00Z","symptoms":"Hydraulic leak",\
                "equipmentStopped":true,"category":"HYDRAULIC","severity":3,"productionImpact":4,"safetyRisk":2}"""
                .formatted(equipmentId)).andExpect(status().isCreated());
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                report(get(PATH).param("equipmentId", equipmentId))
                        .andExpect(jsonPath("$.total.events").value(2)));
    }

    ResultActions report(MockHttpServletRequestBuilder request) throws Exception {
        return call(manager, request, null);
    }

    @Test
    void theLastTwelveMonthsAddUpInEveryGrouping() throws Exception {
        report(get(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2025-12-01"))
                .andExpect(jsonPath("$.to").value("2026-11-02"))
                .andExpect(jsonPath("$.timeZone").value("Asia/Colombo"))
                .andExpect(jsonPath("$.total.totalHours").value(7.25))
                .andExpect(jsonPath("$.total.plannedHours").value(3.0))
                .andExpect(jsonPath("$.total.unplannedHours").value(4.25))
                .andExpect(jsonPath("$.total.events").value(3))
                .andExpect(jsonPath("$.total.cost").value(265.0))
                .andExpect(jsonPath("$.byEquipment[*].assetCode").value(contains("MIX-01", "PRS-01")))
                .andExpect(jsonPath("$.byEquipment[*].costSource").value(contains("DEPARTMENT", "EQUIPMENT")))
                .andExpect(jsonPath("$.byEquipment[*].figures.totalHours").value(contains(4.0, 3.25)))
                .andExpect(jsonPath("$.byEquipment[*].figures.cost").value(contains(240.0, 25.0)))
                .andExpect(jsonPath("$.byDepartment[*].name").value(contains("Mixing", "Production")))
                .andExpect(jsonPath("$.byDepartment[*].figures.unplannedHours").value(contains(4.0, 0.25)))
                .andExpect(jsonPath("$.byFailureCategory", hasSize(2)))
                .andExpect(jsonPath("$.byFailureCategory[0].category").value(nullValue()))
                .andExpect(jsonPath("$.byFailureCategory[0].figures.totalHours").value(7.0))
                .andExpect(jsonPath("$.byFailureCategory[1].category").value("HYDRAULIC"))
                .andExpect(jsonPath("$.byFailureCategory[1].figures.totalHours").value(0.25))
                .andExpect(jsonPath("$.byMonth", hasSize(12)))
                .andExpect(jsonPath("$.byMonth[0].month").value("2025-12"))
                .andExpect(jsonPath("$.byMonth[0].figures.totalHours").value(0.0))
                .andExpect(jsonPath("$.byMonth[10].month").value("2026-10"))
                .andExpect(jsonPath("$.byMonth[10].figures.plannedHours").value(3.0))
                .andExpect(jsonPath("$.byMonth[10].figures.unplannedHours").value(1.0))
                .andExpect(jsonPath("$.byMonth[10].figures.cost").value(60.0))
                .andExpect(jsonPath("$.byMonth[11].figures.unplannedHours").value(3.25))
                .andExpect(jsonPath("$.byMonth[11].figures.cost").value(205.0));
    }

    @Test
    void thePeriodTheDepartmentAndTheEquipmentNarrowTheReport() throws Exception {
        report(get(PATH).param("from", "2026-10-01").param("to", "2026-10-31"))
                .andExpect(jsonPath("$.total.totalHours").value(4.0))
                .andExpect(jsonPath("$.total.cost").value(60.0))
                .andExpect(jsonPath("$.byMonth", hasSize(1)));
        report(get(PATH).param("departmentId", production))
                .andExpect(jsonPath("$.total.totalHours").value(3.25))
                .andExpect(jsonPath("$.byDepartment[*].name").value(contains("Production")));
        report(get(PATH).param("equipmentId", mixer))
                .andExpect(jsonPath("$.total.totalHours").value(4.0))
                .andExpect(jsonPath("$.byEquipment[*].equipmentId").value(contains(mixer)));
        report(get(PATH).param("equipmentId", mixer).param("departmentId", production))
                .andExpect(jsonPath("$.total.events").value(0));
    }

    @Test
    void openDowntimeGrowsUntilNow() throws Exception {
        clock.advance(Duration.ofMinutes(10));

        report(get(PATH).param("equipmentId", press))
                .andExpect(jsonPath("$.total.unplannedHours").value(0.42))
                .andExpect(jsonPath("$.total.cost").value(41.67));
    }

    @Test
    void anotherOrganizationSeesNoneOfIt() throws Exception {
        Registered elsewhere = OrganizationTestSupport.registerAndLogIn(mvc);
        String theirManager = logIn(testUsers.create(elsewhere.organizationId(), "MAINTENANCE_MANAGER"));
        String theirs = equipment(theirManager, "PRS-01", "\"downtimeCostPerHour\":1000");
        record(theirManager, theirs, "2026-10-10T00:00:00Z", "2026-10-10T10:00:00Z", "BREAKDOWN");

        report(get(PATH)).andExpect(jsonPath("$.total.totalHours").value(7.25));
        call(theirManager, get(PATH), null)
                .andExpect(jsonPath("$.total.totalHours").value(10.0))
                .andExpect(jsonPath("$.byEquipment[*].equipmentId").value(contains(theirs)));
        for (String filter : new String[] {"equipmentId", "departmentId"}) {
            call(theirManager, get(PATH).param(filter, filter.equals("equipmentId") ? press : production), null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total.events").value(0))
                    .andExpect(jsonPath("$.byEquipment").value(empty()));
        }
    }

    @Test
    void thePeriodMustMakeSense() throws Exception {
        report(get(PATH).param("from", "2026-10-02").param("to", "2026-10-01"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_PERIOD"));
        report(get(PATH).param("from", "2021-11-01").param("to", "2026-11-02"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_PERIOD"));
        report(get(PATH).param("from", "2021-11-02").param("to", "2026-11-02")).andExpect(status().isOk());
        report(get(PATH).param("from", "last week")).andExpect(status().isBadRequest());
    }

    @Test
    void onlyRolesThatMayViewReports() throws Exception {
        call(logIn(testUsers.create(factory.organizationId(), "FACTORY_MANAGER")), get(PATH), null)
                .andExpect(status().isOk());
        call(supervisor, get(PATH), null).andExpect(status().isForbidden());
        call(factory.token(), get(PATH), null).andExpect(status().isForbidden());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }
}
