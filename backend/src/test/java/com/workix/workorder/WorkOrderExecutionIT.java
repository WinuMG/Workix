package com.workix.workorder;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.testsupport.MutableClock;
import com.workix.workorder.IssuedParts.OutstandingPart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Executing (US-05.2), verifying, rejecting and cancelling (US-05.3) work orders through the API, including the
 * concurrency rule of sub-task 05.2.4: of two changes of the same order at the same time exactly one succeeds and the
 * other gets 409.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class,
        WorkOrderExecutionIT.PartsConfiguration.class})
@RecordApplicationEvents
class WorkOrderExecutionIT {

    static final String PATH = "/api/v1/work-orders";
    /** {@link IdentityTestSupport#T0} is 2026-11-02 08:00 UTC; test organizations have no settings, so UTC applies. */
    static final String TODAY = "2026-11-02";

    /** Stands in for inventory (US-09.2): parts issued to a work order and not yet returned or consumed. */
    @TestConfiguration(proxyBeanMethods = false)
    static class PartsConfiguration {

        static final Map<UUID, List<OutstandingPart>> OUTSTANDING = new ConcurrentHashMap<>();

        @Bean
        IssuedParts testIssuedParts() {
            return workOrderId -> OUTSTANDING.getOrDefault(workOrderId, List.of());
        }
    }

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
    UserAccount managerAccount;
    UserAccount raviAccount;
    UserAccount nimalAccount;
    UserAccount kamalAccount;
    String manager;
    UUID ravi;
    String raviToken;
    UUID nimal;
    String nimalToken;
    String kamalToken;
    String equipment;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        raviAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        ravi = raviAccount.getId();
        nimalAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        nimal = nimalAccount.getId();
        kamalAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        logInEveryone();
        equipment = id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PMP-%s","name":"Cooling pump","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8))).andExpect(status().isCreated()));
    }

    void logInEveryone() throws Exception {
        manager = logIn(managerAccount);
        raviToken = logIn(raviAccount);
        nimalToken = logIn(nimalAccount);
        kamalToken = logIn(kamalAccount);
    }

    /** Moves time on; access tokens last 15 minutes, so everyone logs in again. */
    void advance(Duration duration) throws Exception {
        clock.advance(duration);
        logInEveryone();
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String read(String id) throws Exception {
        return call(manager, get(PATH + "/" + id), null).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    long version(String id) throws Exception {
        return ((Number) JsonPath.read(read(id), "$.version")).longValue();
    }

    List<String> taskIds(String id) throws Exception {
        return JsonPath.read(read(id), "$.tasks[*].id");
    }

    /** An order led by Ravi with Nimal helping and a two-task checklist. */
    String assignedOrder() throws Exception {
        return id(call(manager, post(PATH), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Replace seal","priority":"HIGH",\
                "estimatedMinutes":90,"tasks":["Close valves","Replace seal"],\
                "assignment":{"leadTechnicianId":"%s","helperIds":["%s"]}}""".formatted(equipment, ravi, nimal))
                .andExpect(status().isCreated()));
    }

    ResultActions action(String token, String id, String action, String body) throws Exception {
        return call(token, post(PATH + "/" + id + "/" + action), body);
    }

    ResultActions action(String token, String id, String action) throws Exception {
        return action(token, id, action, "{\"version\":%d}".formatted(version(id)));
    }

    ResultActions checkTask(String token, String id, String taskId, String result, String note) throws Exception {
        return call(token, put(PATH + "/" + id + "/tasks/" + taskId + "/result"),
                "{\"result\":\"%s\",\"note\":%s,\"version\":%d}".formatted(result,
                        note == null ? "null" : "\"" + note + "\"", version(id)));
    }

    ResultActions logHours(String token, String id, UUID technician, String hours) throws Exception {
        return call(token, post(PATH + "/" + id + "/labor"), "{\"technicianId\":%s,\"workDate\":\"%s\",\"hours\":%s}"
                .formatted(technician == null ? "null" : "\"" + technician + "\"", TODAY, hours));
    }

    ResultActions complete(String token, String id) throws Exception {
        return action(token, id, "complete", """
                {"workNotes":"Seal replaced, no leaks","partsUsed":"1 seal kit","version":%d}""".formatted(version(id)));
    }

    /** Started by Ravi, checklist done, hours logged, completed after one hour of work. */
    String completedOrder() throws Exception {
        String id = assignedOrder();
        action(raviToken, id, "start").andExpect(status().isOk());
        for (String task : taskIds(id)) {
            checkTask(raviToken, id, task, "DONE", null).andExpect(status().isOk());
        }
        logHours(raviToken, id, null, "1.00").andExpect(status().isOk());
        advance(Duration.ofMinutes(60));
        complete(raviToken, id).andExpect(status().isOk());
        return id;
    }

    String equipmentStatus() throws Exception {
        return JsonPath.read(call(manager, get("/api/v1/equipment/" + equipment), null)
                .andReturn().getResponse().getContentAsString(), "$.status");
    }

    @Nested
    class Executing {

        @Test
        void theLeadRunsTheWorkFromStartToCompletion() throws Exception {
            String id = assignedOrder();

            action(raviToken, id, "start").andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andExpect(jsonPath("$.execution.startedAt").value("2026-11-02T08:00:00Z"))
                    .andExpect(jsonPath("$.execution.estimatedMinutes").value(90));
            advance(Duration.ofMinutes(20));
            action(raviToken, id, "hold", """
                    {"reason":"WAITING_FOR_PARTS","note":"Seal kit on order","version":%d}""".formatted(version(id)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ON_HOLD"))
                    .andExpect(jsonPath("$.execution.holdReason").value("WAITING_FOR_PARTS"))
                    .andExpect(jsonPath("$.execution.holdNote").value("Seal kit on order"));
            advance(Duration.ofHours(2));
            action(raviToken, id, "resume").andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andExpect(jsonPath("$.execution.holdReason").doesNotExist());
            List<String> tasks = taskIds(id);
            checkTask(raviToken, id, tasks.get(0), "DONE", null).andExpect(status().isOk());
            checkTask(raviToken, id, tasks.get(1), "NOT_DONE", "Seal was fine, only cleaned")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.tasks[1].result").value("NOT_DONE"))
                    .andExpect(jsonPath("$.tasks[1].resultNote").value("Seal was fine, only cleaned"));
            logHours(raviToken, id, null, "1.25").andExpect(status().isOk());
            logHours(nimalToken, id, null, "0.75").andExpect(status().isOk());
            advance(Duration.ofMinutes(25));
            complete(raviToken, id).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.execution.workNotes").value("Seal replaced, no leaks"))
                    .andExpect(jsonPath("$.execution.partsUsed").value("1 seal kit"))
                    .andExpect(jsonPath("$.execution.completedAt").value("2026-11-02T10:45:00Z"))
                    // 20 minutes before the hold and 25 after it.
                    .andExpect(jsonPath("$.execution.workedMinutes").value(45))
                    .andExpect(jsonPath("$.execution.laborHours").value(2.0))
                    .andExpect(jsonPath("$.labor", hasSize(2)))
                    .andExpect(jsonPath("$.history[*].action").value(contains("CREATED", "ASSIGNED", "STARTED",
                            "HELD", "RESUMED", "COMPLETED")))
                    .andExpect(jsonPath("$.history[3].reason").value("Waiting for parts: Seal kit on order"));

            assertThat(events.stream(WorkOrderStatusChanged.class).map(event -> event.newStatus().name()))
                    .containsExactly("ASSIGNED", "IN_PROGRESS", "ON_HOLD", "IN_PROGRESS", "COMPLETED");
        }

        @Test
        void onlyTheLeadOrAManagerChangesTheStatus() throws Exception {
            String id = assignedOrder();

            action(nimalToken, id, "start").andExpect(status().isForbidden());
            action(kamalToken, id, "start").andExpect(status().isForbidden());
            action(manager, id, "start").andExpect(status().isOk());
            action(nimalToken, id, "hold", """
                    {"reason":"WAITING_FOR_ACCESS","version":%d}""".formatted(version(id)))
                    .andExpect(status().isForbidden());
            checkTask(nimalToken, id, taskIds(id).getFirst(), "DONE", null).andExpect(status().isForbidden());
            complete(nimalToken, id).andExpect(status().isForbidden());
            assertThat(JsonPath.<String>read(read(id), "$.status")).isEqualTo("IN_PROGRESS");
        }

        @Test
        void completionNeedsChecklistResultsLaborAndNotes() throws Exception {
            String id = assignedOrder();
            action(raviToken, id, "start").andExpect(status().isOk());

            complete(raviToken, id).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("CHECKLIST_INCOMPLETE"))
                    .andExpect(jsonPath("$.detail").value("2 of 2 checklist tasks have no result yet."));
            for (String task : taskIds(id)) {
                checkTask(raviToken, id, task, "NOT_APPLICABLE", null).andExpect(status().isOk());
            }
            complete(raviToken, id).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("LABOR_MISSING"));
            action(raviToken, id, "complete", """
                    {"workNotes":" ","partsUsed":"None","version":%d}""".formatted(version(id)))
                    .andExpect(status().isBadRequest());
            checkTask(raviToken, id, taskIds(id).getFirst(), "NOT_DONE", null)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("TASK_NOTE_REQUIRED"));
        }

        @Test
        void aHoldNeedsAReasonAndOtherNeedsANote() throws Exception {
            String id = assignedOrder();
            action(raviToken, id, "start").andExpect(status().isOk());

            action(raviToken, id, "hold", "{\"version\":%d}".formatted(version(id))).andExpect(status().isBadRequest());
            action(raviToken, id, "hold", "{\"reason\":\"OTHER\",\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("HOLD_NOTE_REQUIRED"));
        }

        @Test
        void wrongStepsAreConflicts() throws Exception {
            String id = assignedOrder();

            action(raviToken, id, "resume").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
            complete(raviToken, id).andExpect(status().isConflict());
            action(manager, id, "verify").andExpect(status().isConflict());
        }

        @Test
        void startingOnStoppedEquipmentPutsItUnderMaintenance() throws Exception {
            // Downtime (US-06.2) stops equipment; until then the test stops it directly.
            jdbc.update("update equipment set status = 'STOPPED' where id = ?::uuid", equipment);
            String id = assignedOrder();

            action(raviToken, id, "start").andExpect(status().isOk());

            assertThat(equipmentStatus()).isEqualTo("UNDER_MAINTENANCE");
            assertThat(events.stream(EquipmentStatusChanged.class)).singleElement()
                    .satisfies(event -> assertThat(event.reason()).startsWith("Work order WO-").endsWith("started"));
        }

        @Test
        void startingOnRunningEquipmentLeavesItRunning() throws Exception {
            String id = assignedOrder();

            action(raviToken, id, "start").andExpect(status().isOk());

            assertThat(equipmentStatus()).isEqualTo("RUNNING");
        }
    }

    @Nested
    class LaborAndNotes {

        @Test
        void techniciansLogTheirOwnHoursAndTheLeadLogsForOthers() throws Exception {
            String id = assignedOrder();
            action(raviToken, id, "start").andExpect(status().isOk());

            logHours(nimalToken, id, null, "2.00").andExpect(status().isOk())
                    .andExpect(jsonPath("$.labor[0].technician.id").value(nimal.toString()))
                    .andExpect(jsonPath("$.labor[0].recordedBy.id").value(nimal.toString()));
            logHours(nimalToken, id, ravi, "1.00").andExpect(status().isForbidden());
            logHours(kamalToken, id, null, "1.00").andExpect(status().isForbidden());
            logHours(raviToken, id, nimal, "1.50").andExpect(status().isOk());
            logHours(raviToken, id, nimal, "21.00").andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("LABOR_DAY_EXCEEDED"));
            call(raviToken, post(PATH + "/" + id + "/labor"),
                    "{\"workDate\":\"2026-11-03\",\"hours\":1}").andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("LABOR_DATE_IN_FUTURE"));
            logHours(raviToken, id, null, "0").andExpect(status().isBadRequest());
            logHours(raviToken, id, null, "24.5").andExpect(status().isBadRequest());
        }

        @Test
        void laborIsRemovedByWhoeverRecordedItOrTheLead() throws Exception {
            String id = assignedOrder();
            action(raviToken, id, "start").andExpect(status().isOk());
            String entry = JsonPath.read(logHours(nimalToken, id, null, "2.00").andReturn().getResponse()
                    .getContentAsString(), "$.labor[0].id");

            call(kamalToken, delete(PATH + "/" + id + "/labor/" + entry), null).andExpect(status().isForbidden());
            call(nimalToken, delete(PATH + "/" + id + "/labor/" + entry), null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.labor", hasSize(0)));
            call(raviToken, delete(PATH + "/" + id + "/labor/" + UUID.randomUUID()), null)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_LABOR"));
        }

        @Test
        void peopleOnTheOrderWriteProgressNotes() throws Exception {
            String id = assignedOrder();

            call(nimalToken, post(PATH + "/" + id + "/notes"), "{\"text\":\"Pump casing is cracked too\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.notes[0].text").value("Pump casing is cracked too"))
                    .andExpect(jsonPath("$.notes[0].author.id").value(nimal.toString()));
            call(kamalToken, post(PATH + "/" + id + "/notes"), "{\"text\":\"Not my job\"}")
                    .andExpect(status().isForbidden());
            call(raviToken, post(PATH + "/" + id + "/notes"), "{\"text\":\" \"}").andExpect(status().isBadRequest());
        }

        @Test
        void hoursAndNotesDoNotMakeTheLeadsCopyStale() throws Exception {
            String id = assignedOrder();
            action(raviToken, id, "start").andExpect(status().isOk());
            long seenByLead = version(id);

            logHours(nimalToken, id, null, "1.00").andExpect(status().isOk());
            call(nimalToken, post(PATH + "/" + id + "/notes"), "{\"text\":\"Halfway\"}").andExpect(status().isOk());

            action(raviToken, id, "hold", """
                    {"reason":"WAITING_FOR_ACCESS","version":%d}""".formatted(seenByLead)).andExpect(status().isOk());
        }
    }

    @Nested
    class Verifying {

        @Test
        void verifyingClosesTheOrderAndAnnouncesMaintenanceCompleted() throws Exception {
            String id = completedOrder();
            advance(Duration.ofMinutes(30));

            action(manager, id, "verify").andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CLOSED"))
                    .andExpect(jsonPath("$.execution.verifiedAt").value("2026-11-02T09:30:00Z"))
                    .andExpect(jsonPath("$.execution.closedAt").value("2026-11-02T09:30:00Z"))
                    .andExpect(jsonPath("$.execution.verifiedBy.id").exists())
                    .andExpect(jsonPath("$.execution.workedMinutes").value(60));

            assertThat(events.stream(MaintenanceCompleted.class)).singleElement().satisfies(event -> {
                assertThat(event.workOrderId()).hasToString(id);
                assertThat(event.equipmentId()).hasToString(equipment);
                assertThat(event.completedAt()).isEqualTo(T0.plus(Duration.ofMinutes(60)));
            });
        }

        @Test
        void rejectingSendsTheWorkBackWithAReason() throws Exception {
            String id = completedOrder();

            action(manager, id, "reject", "{\"version\":%d}".formatted(version(id))).andExpect(status().isBadRequest());
            action(manager, id, "reject", """
                    {"reason":"Still leaking at the flange","version":%d}""".formatted(version(id)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andExpect(jsonPath("$.execution.completedAt").doesNotExist())
                    .andExpect(jsonPath("$.history[-1:].reason").value(contains("Still leaking at the flange")));
            assertThat(events.stream(MaintenanceCompleted.class)).isEmpty();
        }

        @Test
        void techniciansCannotVerifyRejectOrCancel() throws Exception {
            String id = completedOrder();

            action(raviToken, id, "verify").andExpect(status().isForbidden());
            action(raviToken, id, "reject", "{\"reason\":\"x\",\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isForbidden());
            action(raviToken, assignedOrder(), "cancel", "{\"reason\":\"x\",\"version\":0}")
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    class Cancelling {

        @Test
        void openAssignedOrOnHoldOrdersAreCancelledWithAReason() throws Exception {
            String id = assignedOrder();

            action(manager, id, "cancel", """
                    {"reason":"Duplicate of WO-000001","version":%d}""".formatted(version(id)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.execution.cancellationReason").value("Duplicate of WO-000001"));
        }

        @Test
        void workInProgressCannotBeCancelled() throws Exception {
            String id = assignedOrder();
            action(raviToken, id, "start").andExpect(status().isOk());

            action(manager, id, "cancel", "{\"reason\":\"Stop\",\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
        }

        @Test
        void issuedPartsMustBeReturnedOrConsumedFirst() throws Exception {
            String id = assignedOrder();
            UUID orderId = UUID.fromString(id);
            PartsConfiguration.OUTSTANDING.put(orderId,
                    List.of(new OutstandingPart("BRG-6204", "Ball bearing 6204", new BigDecimal("2.000"), "pcs")));
            try {
                action(manager, id, "cancel", "{\"reason\":\"Not needed\",\"version\":%d}".formatted(version(id)))
                        .andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.code").value("PARTS_NOT_SETTLED"))
                        .andExpect(jsonPath("$.detail").value("Return these parts or record them as consumed "
                                + "before cancelling: 2 pcs BRG-6204 Ball bearing 6204."));
                assertThat(JsonPath.<String>read(read(id), "$.status")).isEqualTo("ASSIGNED");
            } finally {
                PartsConfiguration.OUTSTANDING.remove(orderId);
            }
            action(manager, id, "cancel", "{\"reason\":\"Not needed\",\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isOk());
        }
    }

    /** Sub-task 05.2.4: two users change the same order at the same time; exactly one wins, the other gets 409. */
    @Nested
    class AtTheSameTime {

        List<Integer> together(String token1, String token2, String id, String action, String body1, String body2)
                throws Exception {
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch ready = new CountDownLatch(2);
            try {
                List<Future<Integer>> results = new ArrayList<>();
                for (String[] request : new String[][] {{token1, body1}, {token2, body2}}) {
                    Callable<Integer> call = () -> {
                        ready.countDown();
                        ready.await();
                        return action(request[0], id, action, request[1]).andReturn().getResponse().getStatus();
                    };
                    results.add(pool.submit(call));
                }
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> result : results) {
                    statuses.add(result.get());
                }
                return statuses;
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void twoStarts() throws Exception {
            String id = assignedOrder();
            String body = "{\"version\":%d}".formatted(version(id));

            assertThat(together(raviToken, manager, id, "start", body, body)).containsExactlyInAnyOrder(200, 409);
            assertThat(JsonPath.<List<String>>read(read(id), "$.history[*].action"))
                    .containsExactly("CREATED", "ASSIGNED", "STARTED");
        }

        @Test
        void holdAgainstComplete() throws Exception {
            String id = assignedOrder();
            action(raviToken, id, "start").andExpect(status().isOk());
            for (String task : taskIds(id)) {
                checkTask(raviToken, id, task, "DONE", null).andExpect(status().isOk());
            }
            logHours(raviToken, id, null, "1.00").andExpect(status().isOk());
            long seen = version(id);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Integer> hold = pool.submit(() -> action(raviToken, id, "hold",
                        "{\"reason\":\"WAITING_FOR_ACCESS\",\"version\":%d}".formatted(seen))
                        .andReturn().getResponse().getStatus());
                Future<Integer> complete = pool.submit(() -> action(manager, id, "complete",
                        "{\"workNotes\":\"Done\",\"partsUsed\":\"None\",\"version\":%d}".formatted(seen))
                        .andReturn().getResponse().getStatus());
                assertThat(List.of(hold.get(), complete.get())).containsExactlyInAnyOrder(200, 409);
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void twoVerifications() throws Exception {
            String id = completedOrder();
            String body = "{\"version\":%d}".formatted(version(id));

            assertThat(together(manager, manager, id, "verify", body, body)).containsExactlyInAnyOrder(200, 409);
            assertThat(JsonPath.<List<String>>read(read(id), "$.history[*].action"))
                    .containsOnlyOnce("VERIFIED");
        }
    }
}
