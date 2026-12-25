package com.workix.priority;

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

import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Priority breakdown and override over HTTP (US-07.2): who may override, the reason and safety-minimum rules as RFC
 * 9457 problems, an override that survives a recalculation, and removing it again.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class PriorityOverrideApiIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    String manager;
    String technician;
    String supervisor;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        manager = logIn(testUsers.create(organization, "MAINTENANCE_MANAGER"));
        technician = logIn(testUsers.create(organization, "MAINTENANCE_TECHNICIAN"));
        supervisor = logIn(testUsers.create(organization, "PRODUCTION_SUPERVISOR"));
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    /** A breakdown on a critical press: C 5, S 4, I 4, R 3, U 5 is 4.05 High (the FR-07 worked example). */
    String[] calculatedOrder() throws Exception {
        String press = id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"CRITICAL"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8))).andExpect(status().isCreated()));
        String report = call(supervisor, post("/api/v1/failures"), """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:45:00Z","symptoms":"Loud knocking",\
                "equipmentStopped":true,"category":"MECHANICAL","severity":4,"productionImpact":4,"safetyRisk":3}"""
                .formatted(press)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return new String[] {JsonPath.read(report, "$.workOrder.id"), JsonPath.read(report, "$.id")};
    }

    String version(String workOrderId) throws Exception {
        return JsonPath.read(call(manager, get("/api/v1/work-orders/" + workOrderId), null).andReturn()
                .getResponse().getContentAsString(), "$.version").toString();
    }

    ResultActions override(String token, String workOrderId, String priority, String reason) throws Exception {
        return call(token, put("/api/v1/work-orders/" + workOrderId + "/priority-override"),
                "{\"priority\":\"%s\",\"reason\":%s,\"version\":%s}".formatted(priority,
                        reason == null ? "null" : "\"" + reason + "\"", version(workOrderId)));
    }

    @Test
    void theBreakdownShowsEachFactorsContribution() throws Exception {
        String workOrder = calculatedOrder()[0];

        call(technician, get("/api/v1/work-orders/" + workOrder + "/priority"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.overridden").value(false))
                .andExpect(jsonPath("$.override").doesNotExist())
                .andExpect(jsonPath("$.calculation.score").value(4.05))
                .andExpect(jsonPath("$.calculation.priority").value("HIGH"))
                .andExpect(jsonPath("$.calculation.safetyMinimum").doesNotExist())
                .andExpect(jsonPath("$.calculation.algorithmVersion").value("PRI-1.0"))
                .andExpect(jsonPath("$.calculation.cause").value("WORK_ORDER_CREATED"))
                .andExpect(jsonPath("$.calculation.factors[*].factor")
                        .value(contains("CRITICALITY", "SEVERITY", "IMPACT", "SAFETY", "URGENCY")))
                .andExpect(jsonPath("$.calculation.factors[*].rating").value(contains(5, 4, 4, 3, 5)))
                .andExpect(jsonPath("$.calculation.factors[0].weight").value(0.20))
                .andExpect(jsonPath("$.calculation.factors[0].contribution").value(1.00));
    }

    @Test
    void aPrioritySetByHandHasNoCalculation() throws Exception {
        String press = id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Press","criticality":"LOW"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8))));
        String workOrder = id(call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Fix","priority":"MEDIUM"}""".formatted(press)));

        call(manager, get("/api/v1/work-orders/" + workOrder + "/priority"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value("MEDIUM"))
                .andExpect(jsonPath("$.calculation").doesNotExist());
        override(manager, workOrder, "HIGH", "Urgent")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PRIORITY_NOT_CALCULATED"));
    }

    @Test
    void onlyManagersOverrideAndAlwaysWithAReason() throws Exception {
        String workOrder = calculatedOrder()[0];

        override(technician, workOrder, "LOW", "Not urgent").andExpect(status().isForbidden());
        override(manager, workOrder, "LOW", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        override(manager, workOrder, "LOW", "   ").andExpect(status().isBadRequest());
        call(manager, put("/api/v1/work-orders/" + workOrder + "/priority-override"),
                "{\"priority\":\"LOW\",\"reason\":\"Old copy\",\"version\":0}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void anOverrideSurvivesRecalculationAndNeverGoesBelowTheSafetyMinimum() throws Exception {
        String[] created = calculatedOrder();
        String workOrder = created[0];

        override(manager, workOrder, "LOW", "Standby press covers the line")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value("LOW"))
                .andExpect(jsonPath("$.overridden").value(true))
                .andExpect(jsonPath("$.override.reason").value("Standby press covers the line"))
                .andExpect(jsonPath("$.override.overriddenBy.fullName").exists())
                .andExpect(jsonPath("$.calculation.priority").value("HIGH"));
        call(manager, get("/api/v1/work-orders/" + workOrder), null)
                .andExpect(jsonPath("$.priority").value("LOW"))
                .andExpect(jsonPath("$.priorityScore").value(4.05));

        // The manager corrects the ratings: R 5 is 4.55 and forces Critical, above the override.
        String report = call(manager, get("/api/v1/failures/" + created[1]), null).andReturn().getResponse()
                .getContentAsString();
        call(manager, put("/api/v1/failures/" + created[1] + "/assessment"),
                "{\"severity\":4,\"productionImpact\":4,\"safetyRisk\":5,\"version\":%s}"
                        .formatted(JsonPath.read(report, "$.version").toString()))
                .andExpect(status().isOk());
        call(manager, get("/api/v1/work-orders/" + workOrder + "/priority"), null)
                .andExpect(jsonPath("$.priority").value("CRITICAL"))
                .andExpect(jsonPath("$.overridden").value(true))
                .andExpect(jsonPath("$.override.priority").value("LOW"))
                .andExpect(jsonPath("$.calculation.score").value(4.55))
                .andExpect(jsonPath("$.calculation.safetyMinimum").value("CRITICAL"));

        override(manager, workOrder, "HIGH", "Still covered")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("OVERRIDE_BELOW_SAFETY_MINIMUM"))
                .andExpect(jsonPath("$.status").value(422));

        call(manager, delete("/api/v1/work-orders/" + workOrder + "/priority-override")
                        .queryParam("version", version(workOrder)), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value("CRITICAL"))
                .andExpect(jsonPath("$.overridden").value(false));
        call(manager, delete("/api/v1/work-orders/" + workOrder + "/priority-override")
                        .queryParam("version", version(workOrder)), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PRIORITY_NOT_OVERRIDDEN"));

        // The test clock stands still, so both entries have the same time.
        assertThat(jdbc.queryForList("""
                select action from audit_log where organization_id = ? and entity_id = ?::uuid
                  and action in ('PRIORITY_OVERRIDDEN', 'PRIORITY_OVERRIDE_REMOVED')""",
                String.class, organization, workOrder))
                .containsExactlyInAnyOrder("PRIORITY_OVERRIDDEN", "PRIORITY_OVERRIDE_REMOVED");
    }
}
