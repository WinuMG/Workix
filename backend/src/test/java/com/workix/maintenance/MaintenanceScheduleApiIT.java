package com.workix.maintenance;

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
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Preventive maintenance over HTTP (US-08.1, US-08.2): schedules with their checklist and the organization's defaults,
 * the rules as RFC 9457 problems, "create work order now" with the checklist copied and the preventive priority, the
 * one-open-order rule (also in the database), and the next due date once the order is verified and closed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class MaintenanceScheduleApiIT {

    static final String PATH = "/api/v1/maintenance-schedules";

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

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        technicianAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        logInEveryone();
        press = equipment();
    }

    void logInEveryone() throws Exception {
        manager = logIn(managerAccount);
        technician = logIn(technicianAccount);
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String equipment() throws Exception {
        return id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8))).andExpect(status().isCreated()));
    }

    /** Every 30 days, first due 2026-11-20 (T0 is 2026-11-02). */
    static String schedule(String equipmentId, String extra) {
        return """
                {"equipmentId":"%s","title":"Lubricate main bearings","maintenanceInstructions":"Grease EP2",\
                "intervalValue":30,"intervalUnit":"DAYS","nextDueDate":"2026-11-20",\
                "tasks":["Clean nipples","Grease bearings"]%s}""".formatted(equipmentId,
                extra.isEmpty() ? "" : "," + extra);
    }

    String version(String path) throws Exception {
        return JsonPath.read(call(manager, get(path), null).andReturn().getResponse().getContentAsString(),
                "$.version").toString();
    }

    @Test
    void aScheduleIsCreatedWithItsChecklistAndTheOrganizationDefaults() throws Exception {
        String created = call(manager, post(PATH), schedule(press, ""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.equipment.id").value(press))
                .andExpect(jsonPath("$.dueBasis").value("FLOATING"))
                .andExpect(jsonPath("$.leadTimeDays").value(7))
                .andExpect(jsonPath("$.gracePeriodDays").value(0))
                .andExpect(jsonPath("$.workOrderDate").value("2026-11-13"))
                .andExpect(jsonPath("$.dueState").value("UPCOMING"))
                .andExpect(jsonPath("$.needsLineShutdown").value(false))
                .andExpect(jsonPath("$.tasks[*].description").value(contains("Clean nipples", "Grease bearings")))
                .andExpect(jsonPath("$.currentWorkOrder").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        call(manager, put(PATH + "/" + id), """
                {"title":"Lubricate bearings","intervalValue":2,"intervalUnit":"WEEKS","dueBasis":"FIXED",\
                "nextDueDate":"2026-11-05","leadTimeDays":3,"gracePeriodDays":2,"needsLineShutdown":true,\
                "tasks":["Grease bearings"],"version":%s}""".formatted(version(PATH + "/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueBasis").value("FIXED"))
                .andExpect(jsonPath("$.workOrderDate").value("2026-11-02"))
                .andExpect(jsonPath("$.dueState").value("DUE_SOON"))
                .andExpect(jsonPath("$.tasks[*].description").value(contains("Grease bearings")));

        call(manager, get(PATH).queryParam("q", "bearings"), null)
                .andExpect(jsonPath("$.content[*].id").value(contains(id)));
        assertThat(jdbc.queryForList("""
                select action from audit_log where organization_id = ? and entity_id = ?::uuid""", String.class,
                organization, id)).containsExactlyInAnyOrder("SCHEDULE_CREATED", "SCHEDULE_UPDATED");
    }

    @Test
    void schedulesAreCheckedAndOnlyManagersKeepThem() throws Exception {
        call(technician, get(PATH), null).andExpect(status().isForbidden());
        call(technician, post(PATH), schedule(press, "")).andExpect(status().isForbidden());

        call(manager, post(PATH), "{\"equipmentId\":\"%s\"}".formatted(press))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field")
                        .value(containsInAnyOrder("title", "intervalValue", "intervalUnit")));
        // The first due date is optional only for operating-hours schedules (US-08.3), so the service asks for it.
        call(manager, post(PATH), """
                {"equipmentId":"%s","title":"Lubricate","intervalValue":30,"intervalUnit":"DAYS"}""".formatted(press))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DUE_DATE_REQUIRED"));
        call(manager, post(PATH), schedule(press, "\"leadTimeDays\":400"))
                .andExpect(status().isBadRequest());
        call(manager, post(PATH), schedule(press, "").replace("\"intervalValue\":30", "\"intervalValue\":0"))
                .andExpect(status().isBadRequest());
        call(manager, post(PATH), schedule(UUID.randomUUID().toString(), ""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_EQUIPMENT"));

        String retired = equipment();
        call(manager, post("/api/v1/equipment/" + retired + "/retire"), "{\"reason\":\"Scrapped\",\"version\":0}")
                .andExpect(status().isOk());
        call(manager, post(PATH), schedule(retired, ""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EQUIPMENT_RETIRED"))
                .andExpect(jsonPath("$.status").value(422));
    }

    @Test
    void creatingTheWorkOrderNowCopiesTheChecklistAndKeepsOneOpenOrder() throws Exception {
        String id = JsonPath.read(call(manager, post(PATH), schedule(press, "\"needsLineShutdown\":true"))
                .andReturn().getResponse().getContentAsString(), "$.id");

        String afterCreate = call(manager, post(PATH + "/" + id + "/work-order"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentWorkOrder.status").value("OPEN"))
                .andReturn().getResponse().getContentAsString();
        String workOrderId = JsonPath.read(afterCreate, "$.currentWorkOrder.id");

        // C 4 (high), S 1, I 4 (line shutdown), R 1, U 1 (due in 18 days) with the default weights: 2.20, Low.
        call(manager, get("/api/v1/work-orders/" + workOrderId), null)
                .andExpect(jsonPath("$.type").value("PREVENTIVE"))
                .andExpect(jsonPath("$.source").value("SCHEDULE"))
                .andExpect(jsonPath("$.scheduleId").value(id))
                .andExpect(jsonPath("$.dueDate").value("2026-11-20"))
                .andExpect(jsonPath("$.maintenanceInstructions").value("Grease EP2"))
                .andExpect(jsonPath("$.tasks[*].description").value(contains("Clean nipples", "Grease bearings")))
                .andExpect(jsonPath("$.priority").value("LOW"))
                .andExpect(jsonPath("$.priorityScore").value(2.20));

        call(manager, post(PATH + "/" + id + "/work-order"), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("WORK_ORDER_ALREADY_OPEN"));

        call(manager, post(PATH + "/" + id + "/pause"), "{\"version\":%s}".formatted(version(PATH + "/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.dueState").value("PAUSED"));
        call(manager, post(PATH + "/" + id + "/work-order"), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SCHEDULE_INACTIVE"));

        call(manager, post(PATH + "/" + id + "/resume"), "{\"version\":%s}".formatted(version(PATH + "/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.currentWorkOrder.id").value(workOrderId));
    }

    @Test
    void theDatabaseAllowsOneUnfinishedOrderPerSchedule() throws Exception {
        String id = JsonPath.read(call(manager, post(PATH), schedule(press, "")).andReturn().getResponse()
                .getContentAsString(), "$.id");
        call(manager, post(PATH + "/" + id + "/work-order"), null).andExpect(status().isOk());

        assertThatThrownBy(() -> jdbc.update("""
                insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                                        schedule_id, equipment_id, priority, status)
                values (?, now(), now(), ?, 999, 'Duplicate', 'PREVENTIVE', 'SCHEDULE', ?::uuid, ?::uuid, 'LOW',
                        'OPEN')""", UUID.randomUUID(), organization, id, press))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_work_order_open_per_schedule");
    }

    @Test
    void closingTheWorkOrderSetsTheNextDueDate() throws Exception {
        String id = JsonPath.read(call(manager, post(PATH), schedule(press, "")).andReturn().getResponse()
                .getContentAsString(), "$.id");
        String workOrderId = JsonPath.read(call(manager, post(PATH + "/" + id + "/work-order"), null)
                .andReturn().getResponse().getContentAsString(), "$.currentWorkOrder.id");
        String order = "/api/v1/work-orders/" + workOrderId;

        call(manager, post(order + "/assign"), "{\"leadTechnicianId\":\"%s\",\"version\":%s}"
                .formatted(technicianAccount.getId(), version(order))).andExpect(status().isOk());
        call(technician, post(order + "/start"), "{\"version\":%s}".formatted(version(order)))
                .andExpect(status().isOk());
        List<String> tasks = JsonPath.read(call(manager, get(order), null).andReturn().getResponse()
                .getContentAsString(), "$.tasks[*].id");
        for (String task : tasks) {
            call(technician, put(order + "/tasks/" + task + "/result"), "{\"result\":\"DONE\",\"version\":%s}"
                    .formatted(version(order))).andExpect(status().isOk());
        }
        call(technician, post(order + "/labor"), "{\"workDate\":\"2026-11-02\",\"hours\":1}")
                .andExpect(status().isOk());
        // Access tokens last 15 minutes: everyone logs in again after the hour of work.
        clock.advance(Duration.ofHours(1));
        logInEveryone();
        call(technician, post(order + "/complete"),
                "{\"workNotes\":\"Greased\",\"partsUsed\":\"None\",\"version\":%s}".formatted(version(order)))
                .andExpect(status().isOk());
        call(manager, post(order + "/verify"), "{\"version\":%s}".formatted(version(order)))
                .andExpect(status().isOk());

        // Floating: completed on 2026-11-02, plus 30 days. The listener runs after the closing is committed.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                call(manager, get(PATH + "/" + id), null)
                        .andExpect(jsonPath("$.nextDueDate").value("2026-12-02"))
                        .andExpect(jsonPath("$.lastCompletedOn").value("2026-11-02"))
                        .andExpect(jsonPath("$.currentWorkOrder").doesNotExist()));
    }
}
