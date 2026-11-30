package com.workix.workorder;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Creating, planning, assigning and listing work orders through the API (US-05.1, sub-tasks 05.1.2 to 05.1.6). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
@RecordApplicationEvents
class WorkOrderIT {

    static final String PATH = "/api/v1/work-orders";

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
    UUID managerId;
    String technician;
    UUID ravi;
    UUID nimal;
    String pump;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        UserAccount managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        managerId = managerAccount.getId();
        manager = logIn(managerAccount);
        UserAccount raviAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        ravi = raviAccount.getId();
        technician = logIn(raviAccount);
        nimal = testUsers.create(organization, "MAINTENANCE_TECHNICIAN").getId();
        pump = equipment(manager, "PMP");
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    // ------------------------------------------------------------------------------------------------------------

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String equipment(String token, String prefix) throws Exception {
        return id(call(token, post("/api/v1/equipment"), """
                {"assetCode":"%s-%s","name":"Cooling pump","criticality":"HIGH"}"""
                .formatted(prefix, UUID.randomUUID().toString().substring(0, 8)))
                .andExpect(status().isCreated()));
    }

    static String body(String equipmentId, String title, String priority, String extra) {
        return """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"%s","priority":"%s"%s}"""
                .formatted(equipmentId, title, priority, extra.isEmpty() ? "" : "," + extra);
    }

    ResultActions create(String title, String priority, String extra) throws Exception {
        return call(manager, post(PATH), body(pump, title, priority, extra));
    }

    String order(String title, String priority, String extra) throws Exception {
        return id(create(title, priority, extra).andExpect(status().isCreated()));
    }

    String read(String id) throws Exception {
        return call(manager, get(PATH + "/" + id), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    long version(String id) throws Exception {
        return ((Number) JsonPath.read(read(id), "$.version")).longValue();
    }

    ResultActions assign(String id, long version, UUID lead, String helpers, String reason) throws Exception {
        return call(manager, post(PATH + "/" + id + "/assign"), """
                {"leadTechnicianId":"%s","helperIds":[%s],"reason":%s,"version":%d}"""
                .formatted(lead, helpers, reason == null ? "null" : "\"" + reason + "\"", version));
    }

    /** Starts the order as the manager (who may act in place of the lead). */
    void start(String id) throws Exception {
        call(manager, post(PATH + "/" + id + "/start"), "{\"version\":%d}".formatted(version(id)))
                .andExpect(status().isOk());
    }

    static String quoted(UUID... ids) {
        return String.join(",", Arrays.stream(ids).map(id -> "\"" + id + "\"").toList());
    }

    List<String> listIds(String query) throws Exception {
        return JsonPath.read(call(manager, get(PATH + query), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.content[*].id");
    }

    List<String> search(String text) throws Exception {
        return JsonPath.read(call(manager, get(PATH).queryParam("q", text), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.content[*].id");
    }

    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class Creating {

        @Test
        void createsAnOpenOrderWithInstructionsAndChecklist() throws Exception {
            create(" Replace pump seal ", "HIGH", """
                    "description":"Leaking at the shaft","maintenanceInstructions":"Close both valves first.",\
                    "dueDate":"2026-11-09","tasks":["Close valves","  ","Replace seal"]""")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.number").value(1))
                    .andExpect(jsonPath("$.numberLabel").value("WO-000001"))
                    .andExpect(jsonPath("$.title").value("Replace pump seal"))
                    .andExpect(jsonPath("$.maintenanceInstructions").value("Close both valves first."))
                    .andExpect(jsonPath("$.status").value("OPEN"))
                    .andExpect(jsonPath("$.source").value("MANUAL"))
                    .andExpect(jsonPath("$.priority").value("HIGH"))
                    .andExpect(jsonPath("$.priorityScore").value(nullValue()))
                    .andExpect(jsonPath("$.dueDate").value("2026-11-09"))
                    .andExpect(jsonPath("$.equipment.id").value(pump))
                    .andExpect(jsonPath("$.equipment.name").value("Cooling pump"))
                    .andExpect(jsonPath("$.leadTechnician").value(nullValue()))
                    .andExpect(jsonPath("$.tasks[*].description").value(contains("Close valves", "Replace seal")))
                    .andExpect(jsonPath("$.history", hasSize(1)))
                    .andExpect(jsonPath("$.history[0].action").value("CREATED"))
                    .andExpect(jsonPath("$.history[0].toStatus").value("OPEN"))
                    .andExpect(jsonPath("$.history[0].changedBy.id").value(managerId.toString()))
                    .andExpect(jsonPath("$.createdBy.id").value(managerId.toString()))
                    .andExpect(jsonPath("$.version").value(0));

            assertThat(events.stream(WorkOrderCreated.class)).singleElement()
                    .satisfies(event -> assertThat(event.organizationId()).isEqualTo(organization));
            assertThat(events.stream(WorkOrderAssigned.class)).isEmpty();
        }

        @Test
        void createsAndAssignsInOneStep() throws Exception {
            create("Replace pump seal", "CRITICAL", """
                    "assignment":{"leadTechnicianId":"%s","helperIds":["%s"]}""".formatted(ravi, nimal))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("ASSIGNED"))
                    .andExpect(jsonPath("$.leadTechnician.id").value(ravi.toString()))
                    .andExpect(jsonPath("$.leadTechnician.fullName").value("Test User"))
                    .andExpect(jsonPath("$.helpers[*].id").value(contains(nimal.toString())))
                    .andExpect(jsonPath("$.history[*].action").value(contains("CREATED", "ASSIGNED")))
                    .andExpect(jsonPath("$.history[1].fromStatus").value("OPEN"))
                    .andExpect(jsonPath("$.history[1].toStatus").value("ASSIGNED"));

            assertThat(events.stream(WorkOrderAssigned.class)).singleElement().satisfies(event -> {
                assertThat(event.newlyAssignedTechnicianIds()).containsExactlyInAnyOrder(ravi, nimal);
                assertThat(event.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
            });
            assertThat(events.stream(WorkOrderStatusChanged.class)).hasSize(1);
        }

        @Test
        void numbersCountUpInEachOrganization() throws Exception {
            order("First", "LOW", "");
            create("Second", "LOW", "").andExpect(jsonPath("$.numberLabel").value("WO-000002"));

            UUID otherOrganization = UUID.randomUUID();
            String otherManager = logIn(testUsers.create(otherOrganization, "MAINTENANCE_MANAGER"));
            call(otherManager, post(PATH), body(equipment(otherManager, "OTH"), "Elsewhere", "LOW", ""))
                    .andExpect(jsonPath("$.number").value(1));
        }

        @Test
        void ordersCreatedAtTheSameTimeGetDifferentNumbers() throws Exception {
            int count = 6;
            ExecutorService pool = Executors.newFixedThreadPool(count);
            try {
                List<Future<Integer>> numbers = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    String title = "Parallel " + i;
                    Callable<Integer> creation = () -> JsonPath.read(create(title, "LOW", "")
                            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                            "$.number");
                    numbers.add(pool.submit(creation));
                }
                List<Integer> taken = new ArrayList<>();
                for (Future<Integer> number : numbers) {
                    taken.add(number.get());
                }
                assertThat(taken).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6);
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void retiredAndUnknownEquipmentIsRejected() throws Exception {
            String press = equipment(manager, "PRS");
            call(manager, post("/api/v1/equipment/" + press + "/retire"), """
                    {"reason":"Scrapped","version":0}""").andExpect(status().isOk());

            call(manager, post(PATH), body(press, "Fix press", "LOW", ""))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("EQUIPMENT_RETIRED"));
            call(manager, post(PATH), body(UUID.randomUUID().toString(), "Fix", "LOW", ""))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_EQUIPMENT"));

            // Another organization's equipment gets the same answer as equipment that does not exist.
            String otherManager = logIn(testUsers.create(UUID.randomUUID(), "MAINTENANCE_MANAGER"));
            call(manager, post(PATH), body(equipment(otherManager, "OTH"), "Fix", "LOW", ""))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_EQUIPMENT"));
            assertThat(events.stream(WorkOrderCreated.class)).isEmpty();
        }

        @Test
        void validatesTheRequest() throws Exception {
            call(manager, post(PATH), "{\"type\":\"CORRECTIVE\",\"title\":\" \"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[*].field")
                            .value(containsInAnyOrder("equipmentId", "title", "priority")));

            String tooMany = String.join(",", Collections.nCopies(51, "\"Task\""));
            create("Too many tasks", "LOW", "\"tasks\":[" + tooMany + "]")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field").value(hasItem("tasks")));
            create("x".repeat(201), "LOW", "").andExpect(status().isBadRequest());
            create("Too many helpers", "LOW", """
                    "assignment":{"leadTechnicianId":"%s","helperIds":[%s]}"""
                    .formatted(ravi, quoted(Stream.generate(UUID::randomUUID).limit(11)
                            .toArray(UUID[]::new))))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void theServerDecidesStatusSourceNumberAndCreator() throws Exception {
            create("Smuggled", "LOW", """
                    "status":"CLOSED","source":"BREAKDOWN","number":999,"createdBy":"%s","priorityScore":5"""
                    .formatted(nimal))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("OPEN"))
                    .andExpect(jsonPath("$.source").value("MANUAL"))
                    .andExpect(jsonPath("$.number").value(1))
                    .andExpect(jsonPath("$.priorityScore").value(nullValue()))
                    .andExpect(jsonPath("$.createdBy.id").value(managerId.toString()));
        }
    }

    @Nested
    class Assigning {

        @Test
        void assigningAnOpenOrderMakesItAssigned() throws Exception {
            String id = order("Replace seal", "HIGH", "");

            assign(id, 0, ravi, quoted(nimal), "Pump specialist")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ASSIGNED"))
                    .andExpect(jsonPath("$.leadTechnician.id").value(ravi.toString()))
                    .andExpect(jsonPath("$.helpers[*].id").value(contains(nimal.toString())))
                    .andExpect(jsonPath("$.history[1].action").value("ASSIGNED"))
                    .andExpect(jsonPath("$.history[1].reason").value("Pump specialist"))
                    .andExpect(jsonPath("$.history[1].helpers[*].id").value(contains(nimal.toString())));

            assertThat(events.stream(WorkOrderAssigned.class)).singleElement().satisfies(event -> {
                assertThat(event.workOrderId()).hasToString(id);
                assertThat(event.reassignment()).isFalse();
                assertThat(event.newlyAssignedTechnicianIds()).containsExactlyInAnyOrder(ravi, nimal);
            });
            assertThat(events.stream(WorkOrderStatusChanged.class)).singleElement()
                    .satisfies(event -> assertThat(event.newStatus()).isEqualTo(WorkOrderStatus.ASSIGNED));
        }

        @Test
        void reassigningKeepsTheChangeInTheHistoryAndNotifiesOnlyTheNewTechnician() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            assign(id, 0, ravi, "", null).andExpect(status().isOk());

            assign(id, version(id), nimal, "", "Ravi is on leave")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ASSIGNED"))
                    .andExpect(jsonPath("$.leadTechnician.id").value(nimal.toString()))
                    .andExpect(jsonPath("$.history[*].action").value(contains("CREATED", "ASSIGNED", "REASSIGNED")))
                    .andExpect(jsonPath("$.history[2].fromStatus").value("ASSIGNED"))
                    .andExpect(jsonPath("$.history[2].toStatus").value("ASSIGNED"))
                    .andExpect(jsonPath("$.history[2].leadTechnician.id").value(nimal.toString()))
                    .andExpect(jsonPath("$.history[2].previousLeadTechnician.id").value(ravi.toString()))
                    .andExpect(jsonPath("$.history[2].reason").value("Ravi is on leave"));

            assertThat(events.stream(WorkOrderAssigned.class)).hasSize(2).last().satisfies(event -> {
                assertThat(event.reassignment()).isTrue();
                assertThat(event.previousLeadTechnicianId()).isEqualTo(ravi);
                assertThat(event.newlyAssignedTechnicianIds()).containsExactly(nimal);
            });
            // A reassignment does not change the status.
            assertThat(events.stream(WorkOrderStatusChanged.class)).hasSize(1);
        }

        @Test
        void theSameTechniciansAgainChangeNothing() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            assign(id, 0, ravi, quoted(nimal), null).andExpect(status().isOk());

            assign(id, version(id), ravi, quoted(nimal), null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.history", hasSize(2)));
            assertThat(events.stream(WorkOrderAssigned.class)).hasSize(1);
        }

        @Test
        void changingOnlyTheHelpersTakesANewVersion() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            assign(id, 0, ravi, quoted(nimal), null).andExpect(status().isOk());
            long before = version(id);

            long after = ((Number) JsonPath.read(assign(id, before, ravi, "", null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.helpers", hasSize(0)))
                    .andReturn().getResponse().getContentAsString(), "$.version")).longValue();

            assertThat(after).isGreaterThan(before).isEqualTo(version(id));
            // Someone still holding the old version cannot overwrite the change.
            assign(id, before, ravi, quoted(nimal), null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        }

        @Test
        void ofTwoAssignmentsAtTheSameTimeExactlyOneWins() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Integer> first = pool.submit(() -> assign(id, 0, ravi, "", null)
                        .andReturn().getResponse().getStatus());
                Future<Integer> second = pool.submit(() -> assign(id, 0, nimal, "", null)
                        .andReturn().getResponse().getStatus());

                assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(200, 409);
            } finally {
                pool.shutdownNow();
            }
            assertThat(JsonPath.<List<String>>read(read(id), "$.history[*].action"))
                    .containsExactly("CREATED", "ASSIGNED");
        }

        @Test
        void aStaleVersionIsRejected() throws Exception {
            String id = order("Replace seal", "HIGH", "");

            assign(id, 5, ravi, "", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE_VERSION"));
            assertThat(JsonPath.<String>read(read(id), "$.status")).isEqualTo("OPEN");
        }

        @Test
        void onlyActiveTechniciansOfTheOrganizationCanBeAssigned() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            UUID storekeeper = testUsers.create(organization, "INVENTORY_MANAGER").getId();
            UUID leaver = testUsers.create(organization, "MAINTENANCE_TECHNICIAN").getId();
            testUsers.disable(leaver);
            UUID stranger = testUsers.create(UUID.randomUUID(), "MAINTENANCE_TECHNICIAN").getId();

            assign(id, 0, UUID.randomUUID(), "", null).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_TECHNICIAN"));
            assign(id, 0, stranger, "", null).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_TECHNICIAN"));
            assign(id, 0, ravi, quoted(stranger), null).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_TECHNICIAN"));
            assign(id, 0, leaver, "", null).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("TECHNICIAN_INACTIVE"));
            assign(id, 0, storekeeper, "", null).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("NOT_A_TECHNICIAN"));
            assign(id, 0, ravi, quoted(nimal, ravi), null).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("LEAD_ALSO_HELPER"));

            String unchanged = read(id);
            assertThat(JsonPath.<String>read(unchanged, "$.status")).isEqualTo("OPEN");
            assertThat(JsonPath.<Integer>read(unchanged, "$.version")).isZero();
            assertThat(events.stream(WorkOrderAssigned.class)).isEmpty();
        }

        @Test
        void retiredEquipmentGetsNoNewTechnicians() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            call(manager, post("/api/v1/equipment/" + pump + "/retire"), """
                    {"reason":"Scrapped","version":0}""").andExpect(status().isOk());

            assign(id, 0, ravi, "", null)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("EQUIPMENT_RETIRED"));
        }

        @Test
        void finishedOrdersCannotBeAssigned() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            assign(id, 0, ravi, "", null).andExpect(status().isOk());
            call(manager, post(PATH + "/" + id + "/cancel"),
                    "{\"reason\":\"No longer needed\",\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isOk());

            assign(id, version(id), nimal, "", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
        }

        @Test
        void workThatHasStartedCanBeReassigned() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            assign(id, 0, ravi, "", null).andExpect(status().isOk());
            start(id);

            assign(id, version(id), nimal, quoted(ravi), "Needs two people")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andExpect(jsonPath("$.leadTechnician.id").value(nimal.toString()))
                    .andExpect(jsonPath("$.helpers[*].id").value(contains(ravi.toString())));
        }
    }

    @Nested
    class Planning {

        @Test
        void thePlanCanChangeUntilTheWorkStarts() throws Exception {
            String id = order("Replace seal", "HIGH", "\"tasks\":[\"Close valves\"]");

            call(manager, put(PATH + "/" + id), """
                    {"title":"Replace seal and bearing","maintenanceInstructions":"Use the puller.",\
                    "priority":"CRITICAL","dueDate":"2026-11-04","tasks":["Close valves","Replace bearing"],\
                    "version":0}""")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.title").value("Replace seal and bearing"))
                    .andExpect(jsonPath("$.maintenanceInstructions").value("Use the puller."))
                    .andExpect(jsonPath("$.priority").value("CRITICAL"))
                    .andExpect(jsonPath("$.tasks[*].description").value(contains("Close valves", "Replace bearing")))
                    .andExpect(jsonPath("$.version").value(not(0)));
        }

        @Test
        void thePlanIsFixedOnceTheWorkStarted() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            assign(id, 0, ravi, "", null).andExpect(status().isOk());
            start(id);

            call(manager, put(PATH + "/" + id), """
                    {"title":"Something else","priority":"LOW","version":%d}""".formatted(version(id)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
        }

        @Test
        void aStaleEditIsRejected() throws Exception {
            String id = order("Replace seal", "HIGH", "");

            call(manager, put(PATH + "/" + id), """
                    {"title":"Something else","priority":"LOW","version":3}""")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        }
    }

    @Nested
    class Listing {

        @Test
        void sortsByPriorityThenScoreThenDueDateThenCreationTime() throws Exception {
            String low = order("Low", "LOW", "");
            clock.advance(Duration.ofMinutes(1));
            String criticalLate = order("Critical late", "CRITICAL", "\"dueDate\":\"2026-11-10\"");
            String criticalSoon = order("Critical soon", "CRITICAL", "\"dueDate\":\"2026-11-05\"");
            String criticalUndated = order("Critical undated", "CRITICAL", "");
            String highScored = order("High 4.40", "HIGH", "");
            String highLowerScore = order("High 3.80", "HIGH", "");
            String highUnscored = order("High unscored", "HIGH", "");
            clock.advance(Duration.ofMinutes(1));
            String mediumFirst = order("Medium first", "MEDIUM", "\"dueDate\":\"2026-11-20\"");
            clock.advance(Duration.ofMinutes(1));
            String mediumSecond = order("Medium second", "MEDIUM", "\"dueDate\":\"2026-11-20\"");
            // What the priority engine (US-07.1) will store.
            jdbc.update("update work_order set priority_score = 4.40 where id = ?::uuid", highScored);
            jdbc.update("update work_order set priority_score = 3.80 where id = ?::uuid", highLowerScore);

            List<String> expected = List.of(criticalSoon, criticalLate, criticalUndated, highScored, highLowerScore,
                    highUnscored, mediumFirst, mediumSecond, low);
            assertThat(listIds("")).containsExactlyElementsOf(expected);
            assertThat(listIds("?sort=priority,desc")).containsExactlyElementsOf(expected);
            assertThat(listIds("?sort=dueDate,asc")).startsWith(criticalSoon, criticalLate, mediumFirst, mediumSecond);
            call(manager, get(PATH + "?size=4&page=1"), null)
                    .andExpect(jsonPath("$.totalElements").value(9))
                    .andExpect(jsonPath("$.content[0].id").value(highLowerScore))
                    .andExpect(jsonPath("$.content[0].priorityScore").value(3.80));
        }

        @Test
        void onlyKnownPropertiesCanBeSortedOn() throws Exception {
            call(manager, get(PATH + "?sort=tasks"), null)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_SORT_PROPERTY"));
            call(manager, get(PATH + "?sort=maintenanceInstructions"), null).andExpect(status().isBadRequest());
        }

        @Test
        void filtersByStatusPriorityTypeEquipmentTechnicianAndDueDate() throws Exception {
            String open = order("Open one", "LOW", "\"dueDate\":\"2026-11-03\"");
            String led = order("Led by Ravi", "HIGH", "\"dueDate\":\"2026-11-08\"");
            assign(led, 0, ravi, "", null).andExpect(status().isOk());
            String helped = order("Ravi helps", "HIGH", "");
            assign(helped, 0, nimal, quoted(ravi), null).andExpect(status().isOk());
            String press = equipment(manager, "PRS");
            String onPress = id(call(manager, post(PATH), body(press, "Press job", "MEDIUM", "")
                    .replace("CORRECTIVE", "PREVENTIVE")).andExpect(status().isCreated()));

            assertThat(listIds("?status=OPEN")).containsExactlyInAnyOrder(open, onPress);
            assertThat(listIds("?status=ASSIGNED&status=OPEN")).hasSize(4);
            assertThat(listIds("?priority=HIGH")).containsExactlyInAnyOrder(led, helped);
            assertThat(listIds("?type=PREVENTIVE")).containsExactly(onPress);
            assertThat(listIds("?equipmentId=" + press)).containsExactly(onPress);
            assertThat(listIds("?technicianId=" + ravi)).containsExactlyInAnyOrder(led, helped);
            assertThat(listIds("?technicianId=" + nimal)).containsExactly(helped);
            assertThat(listIds("?dueFrom=2026-11-04&dueTo=2026-11-30")).containsExactly(led);
        }

        @Test
        void searchesTheTitleAndTheNumber() throws Exception {
            String first = order("Replace 100% of the seals", "LOW", "");
            String second = order("Replace 1000 bolts", "LOW", "");
            String third = order("Grease", "LOW", "");

            assertThat(search("SEALS")).containsExactly(first);
            assertThat(search("100%")).containsExactly(first);
            assertThat(search("_")).isEmpty();
            assertThat(search("WO-000003")).containsExactly(third);
            assertThat(search("wo-2")).containsExactly(second);
            // "1" is work order 1 and also part of both titles.
            assertThat(search("1")).containsExactlyInAnyOrder(first, second);
        }

        @Test
        void showsTheLeadTechnicianAndEquipmentOfEachRow() throws Exception {
            String id = order("Replace seal", "HIGH", "");
            assign(id, 0, ravi, "", null).andExpect(status().isOk());

            call(manager, get(PATH), null)
                    .andExpect(jsonPath("$.content[0].numberLabel").value("WO-000001"))
                    .andExpect(jsonPath("$.content[0].leadTechnician.id").value(ravi.toString()))
                    .andExpect(jsonPath("$.content[0].leadTechnician.fullName").value("Test User"))
                    .andExpect(jsonPath("$.content[0].equipment.id").value(pump))
                    .andExpect(jsonPath("$.content[0].tasks").doesNotExist());
        }
    }

    @Nested
    class Access {

        @Test
        void techniciansCanReadButNotCreateOrAssign() throws Exception {
            String id = order("Replace seal", "HIGH", "");

            call(technician, get(PATH), null).andExpect(status().isOk());
            call(technician, get(PATH + "/" + id), null).andExpect(status().isOk());
            call(technician, post(PATH), body(pump, "Mine", "LOW", "")).andExpect(status().isForbidden());
            call(technician, put(PATH + "/" + id), "{\"title\":\"Mine\",\"priority\":\"LOW\",\"version\":0}")
                    .andExpect(status().isForbidden());
            call(technician, post(PATH + "/" + id + "/assign"),
                    "{\"leadTechnicianId\":\"%s\",\"version\":0}".formatted(ravi))
                    .andExpect(status().isForbidden());
            call(technician, get(PATH + "/technicians"), null).andExpect(status().isForbidden());
        }

        @Test
        void rolesWithoutWorkOrderAccessGetNothing() throws Exception {
            String storekeeper = logIn(testUsers.create(organization, "INVENTORY_MANAGER"));

            call(storekeeper, get(PATH), null).andExpect(status().isForbidden());
        }

        @Test
        void theTechnicianListOnlyHasActiveTechniciansOfTheOrganization() throws Exception {
            UUID leaver = testUsers.create(organization, "MAINTENANCE_TECHNICIAN").getId();
            testUsers.disable(leaver);
            UUID storekeeper = testUsers.create(organization, "INVENTORY_MANAGER").getId();
            UUID stranger = testUsers.create(UUID.randomUUID(), "MAINTENANCE_TECHNICIAN").getId();

            String list = call(manager, get(PATH + "/technicians"), null).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<String> ids = JsonPath.read(list, "$[*].id");

            // The maintenance manager may execute work orders too (access matrix), so they can take one themselves.
            assertThat(ids).containsExactlyInAnyOrder(ravi.toString(), nimal.toString(), managerId.toString());
            assertThat(ids).doesNotContain(leaver.toString(), storekeeper.toString(), stranger.toString());
            assertThat(JsonPath.<List<String>>read(list, "$[*].email")).allMatch(email -> email.contains("@"));
        }
    }
}
