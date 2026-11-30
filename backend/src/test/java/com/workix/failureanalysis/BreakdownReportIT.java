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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reporting a breakdown from start to finish (US-06.1, sub-task 06.1.4): a production supervisor reports it, a
 * corrective work order exists with its priority calculated and stored, and the maintenance manager's correction of the
 * ratings recalculates the priority.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
@RecordApplicationEvents
class BreakdownReportIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ApplicationEvents events;

    UUID organization;
    String manager;
    String supervisor;
    UUID supervisorId;
    String press;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        manager = logIn(testUsers.create(organization, "MAINTENANCE_MANAGER"));
        UserAccount supervisorAccount = testUsers.create(organization, "PRODUCTION_SUPERVISOR");
        supervisorId = supervisorAccount.getId();
        supervisor = logIn(supervisorAccount);
        press = equipment("CRITICAL");
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String equipment(String criticality) throws Exception {
        return id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"%s"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8), criticality))
                .andExpect(status().isCreated()));
    }

    static String report(String equipmentId, String extra) {
        return """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:45:00Z",\
                "symptoms":"Loud knocking from the gearbox\\nOil on the floor","equipmentStopped":true,\
                "category":"MECHANICAL","severity":4,"productionImpact":4,"safetyRisk":3%s}"""
                .formatted(equipmentId, extra.isEmpty() ? "" : "," + extra);
    }

    ResultActions reportBreakdown(String token, String body) throws Exception {
        return call(token, post("/api/v1/failures"), body);
    }

    long assessments(String workOrderId) {
        return jdbc.queryForObject("select count(*) from priority_assessment where work_order_id = ?::uuid",
                Long.class, workOrderId);
    }

    @Test
    void aBreakdownBecomesACorrectiveWorkOrderWithItsPriorityCalculated() throws Exception {
        String created = reportBreakdown(supervisor, report(press, ""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.numberLabel").value("FR-000001"))
                .andExpect(jsonPath("$.status").value("REPORTED"))
                .andExpect(jsonPath("$.equipmentStopped").value(true))
                .andExpect(jsonPath("$.reported.safetyRisk").value(3))
                .andExpect(jsonPath("$.ratings.safetyRisk").value(3))
                .andExpect(jsonPath("$.reportedBy.id").value(supervisorId.toString()))
                .andExpect(jsonPath("$.workOrder.numberLabel").value("WO-000001"))
                // C 5 (critical press), S 4, I 4, R 3, U 5 (stopped): the FR-07 worked example, 4.05 High.
                .andExpect(jsonPath("$.workOrder.priority").value("HIGH"))
                .andExpect(jsonPath("$.workOrder.priorityScore").value(4.05))
                .andReturn().getResponse().getContentAsString();
        String reportId = JsonPath.read(created, "$.id");
        String workOrderId = JsonPath.read(created, "$.workOrder.id");

        call(manager, get("/api/v1/work-orders/" + workOrderId), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("CORRECTIVE"))
                .andExpect(jsonPath("$.source").value("BREAKDOWN"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.failureReportId").value(reportId))
                .andExpect(jsonPath("$.title").value("Mechanical breakdown on " + assetCode()
                        + ": Loud knocking from the gearbox"))
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.priorityScore").value(4.05))
                .andExpect(jsonPath("$.createdBy").doesNotExist());
        assertThat(assessments(workOrderId)).isOne();
        assertThat(events.stream(FailureReported.class)).singleElement()
                .satisfies(event -> assertThat(event.workOrderId()).hasToString(workOrderId));
        // The manager sees it in the list of breakdowns.
        call(manager, get("/api/v1/failures"), null)
                .andExpect(jsonPath("$.content[0].id").value(reportId))
                .andExpect(jsonPath("$.content[0].workOrder.priority").value("HIGH"));
    }

    @Test
    void theManagersCorrectionRecalculatesThePriority() throws Exception {
        String created = reportBreakdown(supervisor, report(press, "")).andReturn().getResponse()
                .getContentAsString();
        String reportId = JsonPath.read(created, "$.id");
        String workOrderId = JsonPath.read(created, "$.workOrder.id");

        // Confirming the reported ratings changes nothing.
        call(manager, put("/api/v1/failures/" + reportId + "/assessment"),
                "{\"severity\":4,\"productionImpact\":4,\"safetyRisk\":3,\"version\":%s}".formatted(
                        JsonPath.read(created, "$.version").toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmedBy.id").exists());
        assertThat(assessments(workOrderId)).isOne();

        String version = JsonPath.read(call(manager, get("/api/v1/failures/" + reportId), null)
                .andReturn().getResponse().getContentAsString(), "$.version").toString();
        call(manager, put("/api/v1/failures/" + reportId + "/assessment"),
                "{\"severity\":4,\"productionImpact\":4,\"safetyRisk\":5,\"version\":%s}".formatted(version))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reported.safetyRisk").value(3))
                .andExpect(jsonPath("$.ratings.safetyRisk").value(5))
                // 4.55 and safety risk 5: Critical.
                .andExpect(jsonPath("$.workOrder.priority").value("CRITICAL"))
                .andExpect(jsonPath("$.workOrder.priorityScore").value(4.55));
        assertThat(assessments(workOrderId)).isEqualTo(2);

        // A stale copy cannot overwrite the correction.
        call(manager, put("/api/v1/failures/" + reportId + "/assessment"),
                "{\"severity\":1,\"productionImpact\":1,\"safetyRisk\":1,\"version\":%s}".formatted(version))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        // The calculated priority cannot be changed by editing the work order's plan.
        call(manager, put("/api/v1/work-orders/" + workOrderId), "{\"title\":\"Fix\",\"priority\":\"LOW\",\"version\":%s}"
                .formatted(JsonPath.read(call(manager, get("/api/v1/work-orders/" + workOrderId), null)
                        .andReturn().getResponse().getContentAsString(), "$.version").toString()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PRIORITY_IS_CALCULATED"));
    }

    @Test
    void runningEquipmentIsLessUrgent() throws Exception {
        reportBreakdown(supervisor, report(press, "").replace("\"equipmentStopped\":true",
                "\"equipmentStopped\":false"))
                .andExpect(status().isCreated())
                // C 5, S 4, I 4, R 3, U 3: 3.85 High.
                .andExpect(jsonPath("$.workOrder.priorityScore").value(3.85))
                .andExpect(jsonPath("$.workOrder.priority").value("HIGH"));
    }

    @Test
    void reportsAreChecked() throws Exception {
        reportBreakdown(supervisor, "{\"equipmentStopped\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("equipmentId", "failedAt",
                        "symptoms", "category", "severity", "productionImpact", "safetyRisk")));
        reportBreakdown(supervisor, report(press, "").replace("\"severity\":4", "\"severity\":6"))
                .andExpect(status().isBadRequest());
        reportBreakdown(supervisor, report(UUID.randomUUID().toString(), ""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_EQUIPMENT"));
        reportBreakdown(supervisor, report(press, "").replace("2026-11-02T07:45:00Z", "2026-11-02T09:00:00Z"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FAILURE_TIME_IN_FUTURE"));

        String otherMachine = equipment("LOW");
        UUID component = UUID.randomUUID();
        jdbc.update("""
                insert into equipment_component (id, created_at, updated_at, organization_id, equipment_id, name)
                values (?, now(), now(), ?, ?::uuid, 'Gearbox')""", component, organization, otherMachine);
        reportBreakdown(supervisor, report(press, "\"componentId\":\"" + component + "\""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_COMPONENT"));
        reportBreakdown(supervisor, report(otherMachine, "\"componentId\":\"" + component + "\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.component.name").value("Gearbox"));

        String retired = equipment("HIGH");
        call(manager, post("/api/v1/equipment/" + retired + "/retire"), "{\"reason\":\"Scrapped\",\"version\":0}")
                .andExpect(status().isOk());
        reportBreakdown(supervisor, report(retired, ""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EQUIPMENT_RETIRED"));
    }

    @Test
    void whoMayDoWhat() throws Exception {
        String technician = logIn(testUsers.create(organization, "MAINTENANCE_TECHNICIAN"));
        String inventory = logIn(testUsers.create(organization, "INVENTORY_MANAGER"));
        String created = reportBreakdown(technician, report(press, "")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String reportId = JsonPath.read(created, "$.id");

        reportBreakdown(inventory, report(press, "")).andExpect(status().isForbidden());
        call(supervisor, get("/api/v1/failures/" + reportId), null).andExpect(status().isForbidden());
        call(technician, get("/api/v1/failures/" + reportId), null).andExpect(status().isOk());
        call(technician, put("/api/v1/failures/" + reportId + "/assessment"),
                "{\"severity\":1,\"productionImpact\":1,\"safetyRisk\":1,\"version\":0}")
                .andExpect(status().isForbidden());
    }

    String assetCode() throws Exception {
        return JsonPath.read(call(manager, get("/api/v1/equipment/" + press), null).andReturn().getResponse()
                .getContentAsString(), "$.assetCode");
    }
}
