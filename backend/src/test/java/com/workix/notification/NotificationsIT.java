package com.workix.notification;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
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
 * In-app notifications from the action to the bell (US-11.1), with every module running: who is notified of what,
 * the unread count, reading, preferences, and that nobody sees another person's or organization's notifications.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class NotificationsIT {

    static final String PATH = "/api/v1/notifications";

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    OrganizationSettingsRepository settings;

    @Autowired
    ApplicationContext context;

    UUID organization;
    UserAccount technicianAccount;
    String manager;
    String technician;
    String storekeeper;
    String press;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        technicianAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        manager = logIn(testUsers.create(organization, "MAINTENANCE_MANAGER"));
        technician = logIn(technicianAccount);
        storekeeper = logIn(testUsers.create(organization, "INVENTORY_MANAGER"));
        press = id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-01","name":"Main press","criticality":"HIGH"}""").andExpect(status().isCreated()));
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

    String list(String token) throws Exception {
        return body(call(token, get(PATH), null).andExpect(status().isOk()));
    }

    List<String> titles(String token) throws Exception {
        return JsonPath.read(list(token), "$.content[*].title");
    }

    int unread(String token) throws Exception {
        return JsonPath.read(body(call(token, get(PATH + "/unread-count"), null).andExpect(status().isOk())),
                "$.unread");
    }

    void waitForUnread(String token, int count) {
        await().atMost(Duration.ofSeconds(15)).until(() -> unread(token) == count);
    }

    String createOrder(String type, String priority, String dueDate, String lead) throws Exception {
        return id(call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"%s","title":"Change the oil","priority":"%s","dueDate":%s,\
                "assignment":%s}""".formatted(press, type, priority, dueDate == null ? "null" : "\"" + dueDate + "\"",
                lead == null ? "null" : "{\"leadTechnicianId\":\"" + lead + "\",\"helperIds\":[]}"))
                .andExpect(status().isCreated()));
    }

    String assignedOrder() throws Exception {
        return createOrder("CORRECTIVE", "MEDIUM", null, technicianAccount.getId().toString());
    }

    /** Runs the job itself, without its lock: ShedLock would skip a second run within a minute. */
    void runOverdueJob() {
        Object job = AopTestUtils.getTargetObject(context.getBean("overdueMaintenanceJob"));
        ReflectionTestUtils.invokeMethod(job, "notifyOverdueMaintenance");
    }

    @Test
    void aBreakdownNotifiesTheManagerButNotTheTechnician() throws Exception {
        String report = body(call(technician, post("/api/v1/failures"), """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:45:00Z","symptoms":"Hydraulic leak",\
                "equipmentStopped":true,"category":"HYDRAULIC","severity":2,"productionImpact":2,"safetyRisk":1}"""
                .formatted(press)).andExpect(status().isCreated()));
        waitForUnread(manager, 1);

        String notification = list(manager);
        assertThat(JsonPath.<String>read(notification, "$.content[0].type")).isEqualTo("BREAKDOWN_REPORTED");
        assertThat(JsonPath.<String>read(notification, "$.content[0].title"))
                .isEqualTo("Breakdown on PRS-01 Main press");
        assertThat(JsonPath.<String>read(notification, "$.content[0].target.type")).isEqualTo("WORK_ORDER");
        assertThat(JsonPath.<String>read(notification, "$.content[0].target.id"))
                .isEqualTo(JsonPath.read(report, "$.workOrder.id"));
        assertThat(JsonPath.<String>read(notification, "$.content[0].createdAt")).isEqualTo("2026-11-02T08:00:00Z");
        assertThat(JsonPath.<String>read(notification, "$.content[0].readAt")).isNull();
        assertThat(unread(technician)).isZero();
    }

    @Test
    void aSafetyCriticalBreakdownAlsoRaisesACriticalWorkOrder() throws Exception {
        call(technician, post("/api/v1/failures"), """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:45:00Z","symptoms":"Guard broken off",\
                "equipmentStopped":true,"category":"MECHANICAL","severity":5,"productionImpact":5,"safetyRisk":5}"""
                .formatted(press)).andExpect(status().isCreated());
        waitForUnread(manager, 2);
        assertThat(titles(manager)).containsExactlyInAnyOrder("Breakdown on PRS-01 Main press",
                "WO-000001 has Critical priority");
        assertThat(JsonPath.<List<Boolean>>read(list(manager), "$.content[*].critical")).containsOnly(true);
    }

    @Test
    void raisingAnOrderToCriticalInItsPlanIsAnnounced() throws Exception {
        String order = createOrder("CORRECTIVE", "LOW", null, null);
        call(manager, put("/api/v1/work-orders/" + order), """
                {"title":"Change the oil","priority":"CRITICAL","version":0}""").andExpect(status().isOk());
        waitForUnread(manager, 1);
        assertThat(titles(manager)).containsExactly("WO-000001 has Critical priority");
    }

    @Test
    void lowStockNotifiesOnceWhenThePartCrossesItsMinimum() throws Exception {
        String part = id(call(storekeeper, post("/api/v1/parts"), """
                {"partNumber":"BRG-6204","name":"Ball bearing","unit":"EA","minimumStock":5,"openingQuantity":8,\
                "openingUnitCost":10}""").andExpect(status().isCreated()));
        for (String change : List.of("-2", "-1", "-1")) {
            call(storekeeper, post("/api/v1/parts/" + part + "/adjustments"),
                    "{\"change\":" + change + ",\"reason\":\"DAMAGED\"}").andExpect(status().isOk());
        }
        waitForUnread(storekeeper, 1);
        String notification = list(storekeeper);
        assertThat(JsonPath.<String>read(notification, "$.content[0].message"))
                .isEqualTo("5 EA available, the minimum is 5 EA.");
        assertThat(JsonPath.<String>read(notification, "$.content[0].target.id")).isEqualTo(part);
    }

    /** Overdue means: the due date plus the grace period lies behind the factory's current day. */
    @Test
    void overdueMaintenanceIsAnnouncedOncePerOrder() throws Exception {
        jdbc.update("""
                insert into organization (id, created_at, updated_at, organization_id, name)
                values (gen_random_uuid(), now(), now(), ?, 'Factory')""", organization);
        TenantContext.runAs(organization, () -> settings.saveAndFlush(
                new OrganizationSettings(SettingsValues.defaults("Asia/Colombo", "USD"))));
        jdbc.update("update organization_settings set pm_grace_period_days = 1 where organization_id = ?",
                organization);
        createOrder("PREVENTIVE", "MEDIUM", "2026-11-02", null);
        createOrder("CORRECTIVE", "MEDIUM", "2026-10-01", null);

        runOverdueJob();
        assertThat(unread(manager)).as("due today is not overdue").isZero();

        // 19:00 UTC on 2 November is already 3 November in Colombo (UTC+5:30).
        clock.set(Instant.parse("2026-11-02T19:00:00Z"));
        manager = logIn(testUsers.create(organization, "MAINTENANCE_MANAGER"));
        runOverdueJob();
        assertThat(unread(manager)).as("within the grace period").isZero();

        clock.set(Instant.parse("2026-11-03T18:29:00Z"));
        manager = logIn(testUsers.create(organization, "MAINTENANCE_MANAGER"));
        runOverdueJob();
        assertThat(unread(manager)).as("one minute before midnight in Colombo").isZero();

        clock.set(Instant.parse("2026-11-03T18:30:00Z"));
        runOverdueJob();
        clock.advance(Duration.ofMinutes(5));
        runOverdueJob();
        assertThat(unread(manager)).isOne();
        String notification = list(manager);
        assertThat(JsonPath.<String>read(notification, "$.content[0].type")).isEqualTo("MAINTENANCE_OVERDUE");
        assertThat(JsonPath.<String>read(notification, "$.content[0].message"))
                .isEqualTo("WO-000001 Change the oil was due on 2 Nov 2026.");
    }

    @Test
    void readingOneAndReadingAll() throws Exception {
        assignedOrder();
        waitForUnread(technician, 1);
        clock.advance(Duration.ofMinutes(1));
        assignedOrder();
        waitForUnread(technician, 2);
        assertThat(titles(technician)).as("newest first")
                .containsExactly("WO-000002 was assigned to you", "WO-000001 was assigned to you");
        String seen = JsonPath.read(list(technician), "$.content[0].createdAt");
        String oldest = JsonPath.read(list(technician), "$.content[1].id");

        clock.advance(Duration.ofMinutes(1));
        call(technician, post(PATH + "/" + oldest + "/read"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").value("2026-11-02T08:02:00Z"));
        assertThat(unread(technician)).isOne();
        clock.advance(Duration.ofMinutes(1));
        call(technician, post(PATH + "/" + oldest + "/read"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").value("2026-11-02T08:02:00Z"));
        call(technician, get(PATH + "?unreadOnly=true"), null)
                .andExpect(jsonPath("$.content[*].title").value(contains("WO-000002 was assigned to you")));

        // A third arrives while the user clicks "mark all as read" on a list that shows two.
        assignedOrder();
        waitForUnread(technician, 2);
        call(technician, post(PATH + "/read-all"), "{\"upTo\":\"" + seen + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(1));
        call(technician, get(PATH + "?unreadOnly=true"), null)
                .andExpect(jsonPath("$.content[*].title").value(contains("WO-000003 was assigned to you")));
        call(technician, post(PATH + "/read-all"), "{}").andExpect(jsonPath("$.unread").value(0));
        assertThat(titles(technician)).as("read ones stay in the list").hasSize(3);
    }

    /** Also the isolation test of these endpoints: notifications have no create endpoint for the shared suite. */
    @Test
    void nobodySeesOrReadsSomeoneElsesNotifications() throws Exception {
        assignedOrder();
        waitForUnread(technician, 1);
        String id = JsonPath.read(list(technician), "$.content[0].id");

        String colleague = logIn(testUsers.create(organization, "MAINTENANCE_TECHNICIAN"));
        String stranger = logIn(testUsers.create(UUID.randomUUID(), "MAINTENANCE_TECHNICIAN"));
        for (String other : List.of(colleague, stranger, manager)) {
            assertThat(titles(other)).isEmpty();
            assertThat(unread(other)).isZero();
            call(other, post(PATH + "/" + id + "/read"), null)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
            call(other, post(PATH + "/read-all"), "{}").andExpect(status().isOk());
        }
        assertThat(unread(technician)).as("still unread for its owner").isOne();
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH + "/unread-count")).andExpect(status().isUnauthorized());
    }

    @Test
    void aTypeCanBeTurnedOffExceptForCriticalItems() throws Exception {
        call(technician, get(PATH + "/preferences"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferences[*].type")
                        .value(contains("WORK_ORDER_ASSIGNED", "CRITICAL_WORK_ORDER", "INVESTIGATION_ASSIGNED")))
                .andExpect(jsonPath("$.preferences[*].inApp").value(contains(true, true, true)));
        call(technician, put(PATH + "/preferences"), """
                {"preferences":[{"type":"WORK_ORDER_ASSIGNED","inApp":false},
                                {"type":"CRITICAL_WORK_ORDER","inApp":false}]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferences[*].inApp").value(contains(false, false, true)));

        assignedOrder();
        createOrder("CORRECTIVE", "CRITICAL", null, technicianAccount.getId().toString());
        // The Critical assignment and the Critical order, but not the ordinary assignment before them.
        waitForUnread(technician, 2);
        assertThat(titles(technician)).containsExactlyInAnyOrder("WO-000002 was assigned to you",
                "WO-000002 has Critical priority");

        call(technician, put(PATH + "/preferences"),
                "{\"preferences\":[{\"type\":\"WORK_ORDER_ASSIGNED\",\"inApp\":true}]}")
                .andExpect(jsonPath("$.preferences[*].inApp").value(contains(true, false, true)));
        assignedOrder();
        waitForUnread(technician, 3);
    }

    @Test
    void preferencesAreValidated() throws Exception {
        for (String invalid : List.of("{}", "{\"preferences\":[]}",
                "{\"preferences\":[{\"type\":\"LOW_STOCK\"}]}", "{\"preferences\":[{\"inApp\":true}]}")) {
            call(technician, put(PATH + "/preferences"), invalid)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }
}
