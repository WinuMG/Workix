package com.workix.recommendation.internal.service;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.shared.tenant.TenantContext;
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
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Recommendations from end to end (US-13.1, US-13.2): found at night or at once, updated instead of repeated, expired,
 * accepted with the work they lead to, completed when it is finished, rejected with a reason, and who may see and
 * decide what. Times are around {@link IdentityTestSupport#T0}, 2026-11-02 08:00 UTC; the organizations have no
 * settings, so the defaults apply.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class RecommendationsIT {

    static final String PATH = "/api/v1/recommendations";
    static final String ORDERS = "/api/v1/work-orders";
    static final String SCHEDULES = "/api/v1/maintenance-schedules";
    static final String INVESTIGATIONS = "/api/v1/investigations";

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    NightlyRecommendations nightly;

    @Autowired
    EffectivenessReviews effectiveness;

    UUID organization;
    UserAccount managerAccount;
    UserAccount storekeeperAccount;
    UserAccount technicianAccount;
    String manager;
    String storekeeper;
    String technician;
    String press;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        storekeeperAccount = testUsers.create(organization, "INVENTORY_MANAGER");
        technicianAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        logInEveryone();
        press = id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"CRITICAL"}""".formatted(suffix()))
                .andExpect(status().isCreated()));
    }

    void logInEveryone() throws Exception {
        manager = logIn(managerAccount);
        storekeeper = logIn(storekeeperAccount);
        technician = logIn(technicianAccount);
    }

    String logIn(UserAccount user) throws Exception {
        return JsonPath.read(body(IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk())), "$.accessToken");
    }

    /** Access tokens last 15 minutes, so everyone logs in again. */
    void advance(Duration duration) throws Exception {
        clock.advance(duration);
        logInEveryone();
    }

    static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    boolean runAtNight() {
        return TenantContext.callAs(organization, nightly::runIfDue);
    }

    List<String> ids(String token, String query) throws Exception {
        return JsonPath.read(body(call(token, get(PATH + query), null).andExpect(status().isOk())), "$.content[*].id");
    }

    String only(String query) throws Exception {
        List<String> found = ids(manager, query);
        assertThat(found).as("recommendations " + query).hasSize(1);
        return found.getFirst();
    }

    String read(String id) throws Exception {
        return body(call(manager, get(PATH + "/" + id), null).andExpect(status().isOk()));
    }

    ResultActions decide(String token, String id, String decision, String fields) throws Exception {
        return call(token, post(PATH + "/" + id + "/" + decision),
                "{%s\"version\":%s}".formatted(fields, JsonPath.read(read(id), "$.version").toString()));
    }

    void awaitStatus(String id, String expected) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(JsonPath.<String>read(read(id), "$.status")).isEqualTo(expected));
    }

    /** Every 30 days, due on 20 November. */
    String schedule(String title) throws Exception {
        return id(call(manager, post(SCHEDULES), """
                {"equipmentId":"%s","title":"%s","intervalValue":30,"intervalUnit":"DAYS",\
                "nextDueDate":"2026-11-20","tasks":[]}""".formatted(press, title))
                .andExpect(status().isCreated()));
    }

    void report(String category) throws Exception {
        call(manager, post("/api/v1/failures"), """
                {"equipmentId":"%s","failedAt":"%s","symptoms":"Hydraulic leak","equipmentStopped":false,\
                "category":"%s","severity":2,"productionImpact":2,"safetyRisk":1}"""
                .formatted(press, clock.instant().minusSeconds(600), category)).andExpect(status().isCreated());
    }

    /** One step of a work order, a minute after the last. */
    void actOnOrder(String order, String action, String fields) throws Exception {
        clock.advance(Duration.ofMinutes(1));
        call(manager, post(ORDERS + "/" + order + "/" + action), "{%s\"version\":%s}".formatted(fields,
                JsonPath.read(body(call(manager, get(ORDERS + "/" + order), null)), "$.version").toString()))
                .andExpect(status().isOk());
    }

    void closeOrder(String order) throws Exception {
        logInEveryone();
        actOnOrder(order, "assign", "\"leadTechnicianId\":\"%s\",".formatted(technicianAccount.getId()));
        actOnOrder(order, "start", "");
        call(manager, post(ORDERS + "/" + order + "/labor"),
                "{\"technicianId\":\"%s\",\"workDate\":\"%s\",\"hours\":1}".formatted(technicianAccount.getId(),
                        clock.instant().toString().substring(0, 10))).andExpect(status().isOk());
        actOnOrder(order, "complete", "\"workNotes\":\"Greased\",\"partsUsed\":\"None\",");
        actOnOrder(order, "verify", "");
    }

    /** Overdue by four days: more than the three days that are allowed. */
    String overdue() throws Exception {
        schedule("Lubricate bearings");
        clock.set(T0.plus(Duration.ofDays(22)));
        logInEveryone();
        assertThat(runAtNight()).isTrue();
        return only("?rule=PM_OVERDUE");
    }

    @Test
    void maintenanceIsRecommendedWhenItIsMoreThanThreeDaysOverdue() throws Exception {
        schedule("Lubricate bearings");
        clock.set(T0.plus(Duration.ofDays(21)));
        logInEveryone();
        assertThat(runAtNight()).isTrue();
        assertThat(ids(manager, "")).as("three days overdue").isEmpty();
        assertThat(runAtNight()).as("a second run the same day").isFalse();

        advance(Duration.ofDays(1));
        assertThat(runAtNight()).isTrue();
        call(manager, get(PATH + "/" + only("")), null)
                .andExpect(jsonPath("$.numberLabel").value("REC-000001"))
                .andExpect(jsonPath("$.rule").value("PM_OVERDUE"))
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.subject.type").value("EQUIPMENT"))
                .andExpect(jsonPath("$.subject.id").value(press))
                .andExpect(jsonPath("$.summary").value("Lubricate bearings is 4 days overdue."))
                .andExpect(jsonPath("$.evidence.metrics[0].value").value(4))
                .andExpect(jsonPath("$.evidence.thresholds[0].value").value(3))
                .andExpect(jsonPath("$.evidence.records[0].type").value("MAINTENANCE_SCHEDULE"))
                .andExpect(jsonPath("$.mayReview").value(true));

        // The next night updates the evidence instead of recommending it again.
        advance(Duration.ofDays(1));
        runAtNight();
        call(manager, get(PATH + "/" + only("")), null)
                .andExpect(jsonPath("$.summary").value("Lubricate bearings is 5 days overdue."));
    }

    @Test
    void theRulesWaitForTheNightInTheFactorysTimeZone() throws Exception {
        clock.set(T0.minus(Duration.ofHours(7)));
        assertThat(runAtNight()).as("01:00").isFalse();
        clock.advance(Duration.ofHours(1));
        assertThat(runAtNight()).as("02:00").isTrue();
    }

    @Test
    void acceptingOverdueMaintenanceCreatesItsWorkOrderAndIsCompletedWithIt() throws Exception {
        String recommendation = overdue();
        assertThat(jdbc.queryForObject("select count(*) from work_order where organization_id = ?", Long.class,
                organization)).as("the preventive job did not run").isZero();

        String accepted = body(decide(manager, recommendation, "accept", "\"note\":\"On Saturday\",")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.reviewNote").value("On Saturday"))
                .andExpect(jsonPath("$.reviewedBy.id").value(managerAccount.getId().toString()))
                .andExpect(jsonPath("$.actions.length()").value(1))
                .andExpect(jsonPath("$.actions[0].type").value("WORK_ORDER"))
                .andExpect(jsonPath("$.actions[0].numberLabel").value("WO-000001"))
                .andExpect(jsonPath("$.actions[0].status").value("OPEN")));

        closeOrder(JsonPath.read(accepted, "$.actions[0].targetId"));
        awaitStatus(recommendation, "COMPLETED");
        assertThat(JsonPath.<String>read(read(recommendation), "$.actions[0].status")).isEqualTo("DONE");

        // Audited: found by the application, decided by the manager, completed by the application.
        // In any order: the fixed test clock gives every entry the same time.
        assertThat(jdbc.queryForList("""
                select coalesce(changes -> 'status' ->> 'after', action) || ' ' || (actor_id is not null)
                from audit_log where organization_id = ? and entity_type = 'RECOMMENDATION'""",
                String.class, organization)).containsExactlyInAnyOrder("RECOMMENDATION_GENERATED false", "ACCEPTED true",
                "IN_PROGRESS true", "COMPLETED false");
    }

    @Test
    void cancelledWorkExpiresTheRecommendationAndTheNextNightRaisesItAgain() throws Exception {
        String recommendation = overdue();
        String accepted = body(decide(manager, recommendation, "accept", "").andExpect(status().isOk()));

        actOnOrder(JsonPath.read(accepted, "$.actions[0].targetId"), "cancel", "\"reason\":\"Created twice\",");
        awaitStatus(recommendation, "EXPIRED");

        advance(Duration.ofDays(1));
        runAtNight();
        assertThat(ids(manager, "?status=PENDING_REVIEW")).hasSize(1).doesNotContain(recommendation);
    }

    @Test
    void maintenanceThatWasPostponedExpiresTheRecommendation() throws Exception {
        String recommendation = overdue();
        String schedule = jdbc.queryForObject("select id::text from maintenance_schedule where organization_id = ?",
                String.class, organization);
        call(manager, post(SCHEDULES + "/" + schedule + "/pause"), "{\"version\":%s}".formatted(JsonPath.read(
                body(call(manager, get(SCHEDULES + "/" + schedule), null)), "$.version").toString()))
                .andExpect(status().isOk());
        awaitStatus(recommendation, "EXPIRED");
    }

    @Test
    void aRepeatFailureIsRecommendedAtOnceAndFollowsItsInvestigation() throws Exception {
        report("HYDRAULIC");
        report("HYDRAULIC");
        report("HYDRAULIC");
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(ids(manager, "?rule=REPEAT_FAILURE")).hasSize(1));
        String recommendation = only("?rule=REPEAT_FAILURE");
        assertThat(JsonPath.<String>read(read(recommendation), "$.priority")).isEqualTo("CRITICAL");

        // A fourth one updates the evidence of the same recommendation.
        report("HYDRAULIC");
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(JsonPath.<String>read(read(recommendation), "$.summary"))
                        .isEqualTo("4 hydraulic failures within 30 days."));
        assertThat(ids(manager, "")).containsExactly(recommendation);

        // Three failures opened an investigation (US-10.1): accepting takes that one instead of a second.
        String investigation = body(call(manager, get(INVESTIGATIONS), null));
        decide(manager, recommendation, "accept", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.actions.length()").value(1))
                .andExpect(jsonPath("$.actions[0].type").value("INVESTIGATION"))
                .andExpect(jsonPath("$.actions[0].targetId")
                        .value(JsonPath.<String>read(investigation, "$.content[0].id")));
        assertThat(JsonPath.<Integer>read(investigation, "$.totalElements")).isOne();

        completeInvestigation(JsonPath.read(investigation, "$.content[0].id"));
        awaitStatus(recommendation, "COMPLETED");
        advance(Duration.ofDays(1));
        runAtNight();
        // By its rule: the work orders of the breakdowns are a repeated corrective recommendation of their own.
        assertThat(ids(manager, "?rule=REPEAT_FAILURE")).as("solved, so not recommended again")
                .containsExactly(recommendation);
    }

    void completeInvestigation(String id) throws Exception {
        call(manager, put(INVESTIGATIONS + "/" + id + "/whys"), """
                {"steps":[{"question":"Why?","answer":"Worn seal"}],"rootCauseIndex":0,"version":%s}"""
                .formatted(investigationVersion(id))).andExpect(status().isOk());
        String action = id(call(manager, post("/api/v1/capa-actions"), """
                {"investigationId":"%s","type":"CORRECTIVE","description":"Replace the seal","dueDate":"2026-12-31"}"""
                .formatted(id)).andExpect(status().isCreated()));
        call(manager, post("/api/v1/capa-actions/" + action + "/done"), "{\"version\":0}")
                .andExpect(status().isOk());
        call(manager, post(INVESTIGATIONS + "/" + id + "/complete"),
                "{\"rootCauseCategory\":\"MACHINE\",\"version\":%s}".formatted(investigationVersion(id)))
                .andExpect(status().isOk());
    }

    String investigationVersion(String id) throws Exception {
        return JsonPath.read(body(call(manager, get(INVESTIGATIONS + "/" + id), null)), "$.version").toString();
    }

    /** The limit was lowered after two failures, so nothing opened an investigation yet. */
    @Test
    void acceptingARepeatFailureWithoutAnInvestigationOpensOne() throws Exception {
        report("ELECTRICAL");
        report("ELECTRICAL");
        jdbc.update("""
                insert into organization_settings (id, created_at, updated_at, organization_id, time_zone, currency,
                                                   repeat_failure_threshold)
                values (gen_random_uuid(), now(), now(), ?, 'UTC', 'USD', 2)""", organization);
        runAtNight();
        String recommendation = only("?rule=REPEAT_FAILURE");
        assertThat(JsonPath.<Integer>read(body(call(manager, get(INVESTIGATIONS), null)), "$.totalElements")).isZero();

        String investigation = JsonPath.read(body(decide(manager, recommendation, "accept", "")
                .andExpect(status().isOk())), "$.actions[0].targetId");

        call(manager, get(INVESTIGATIONS + "/" + investigation), null)
                .andExpect(jsonPath("$.trigger").value("REPEAT_FAILURE"))
                .andExpect(jsonPath("$.openedBy.id").value(managerAccount.getId().toString()))
                .andExpect(jsonPath("$.reports.length()").value(2))
                .andExpect(jsonPath("$.alert.failureCount").value(2));
    }

    String part(boolean critical, int minimum, int opening) throws Exception {
        return id(call(storekeeper, post("/api/v1/parts"), """
                {"partNumber":"SEAL-%s","name":"Seal kit","unit":"SET","critical":%s,"minimumStock":%d,\
                "openingQuantity":%d,"openingUnitCost":5}""".formatted(suffix(), critical, minimum, opening))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.critical").value(critical)));
    }

    void adjust(String part, int change) throws Exception {
        call(storekeeper, post("/api/v1/parts/" + part + "/adjustments"),
                "{\"change\":%d,\"reason\":\"DAMAGED\"}".formatted(change)).andExpect(status().isOk());
    }

    @Test
    void aShortCriticalSpareIsRecommendedAtOnceAndCompletedWhenItIsBack() throws Exception {
        String seal = part(true, 5, 6);
        String ordinary = part(false, 5, 6);
        adjust(seal, -1);
        adjust(ordinary, -4);
        // At the minimum: low on stock, but not below it.
        runAtNight();
        assertThat(ids(manager, "")).isEmpty();

        adjust(seal, -1);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(ids(manager, "")).hasSize(1));
        String recommendation = only("?subjectId=" + seal);
        call(storekeeper, get(PATH + "/" + recommendation), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.rule").value("CRITICAL_STOCK_LOW"))
                .andExpect(jsonPath("$.summary").value("Only 4 SET available, the minimum is 5 SET."))
                .andExpect(jsonPath("$.mayReview").value(true));

        decide(storekeeper, recommendation, "accept", "\"note\":\"Ordered today\",").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.actions.length()").value(1))
                .andExpect(jsonPath("$.actions[0].type").value("PURCHASE_REQUEST"))
                .andExpect(jsonPath("$.actions[0].numberLabel").value("PR-000001"))
                .andExpect(jsonPath("$.actions[0].workStatus").value("DRAFT"));
        call(storekeeper, get("/api/v1/purchase-requests?partId=" + seal), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].origin").value("RECOMMENDATION"));

        call(storekeeper, post("/api/v1/parts/" + seal + "/receipts"), "{\"quantity\":10,\"unitCost\":5}")
                .andExpect(status().isOk());
        awaitStatus(recommendation, "COMPLETED");
    }

    @Test
    void aRejectedRecommendationNeedsAReasonAndStaysQuiet() throws Exception {
        String recommendation = overdue();
        decide(manager, recommendation, "reject", "\"reason\":\" \",").andExpect(status().isBadRequest());
        decide(manager, recommendation, "reject", "\"reason\":\"Machine is replaced\",").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reviewNote").value("Machine is replaced"));
        decide(manager, recommendation, "accept", "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));

        advance(Duration.ofDays(1));
        runAtNight();
        assertThat(ids(manager, "")).as("the night after").containsExactly(recommendation);

        advance(Duration.ofDays(30));
        runAtNight();
        assertThat(ids(manager, "?status=PENDING_REVIEW")).as("a month later").hasSize(1);
    }

    @Test
    void aDecisionOnOldEvidenceIsRefused() throws Exception {
        String recommendation = overdue();
        String seen = JsonPath.read(read(recommendation), "$.version").toString();
        advance(Duration.ofDays(1));
        runAtNight();
        call(manager, post(PATH + "/" + recommendation + "/accept"), "{\"version\":%s}".formatted(seen))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void aProblemThatWasSolvedInTheMeantimeCannotBeAccepted() throws Exception {
        String recommendation = overdue();
        // Behind the application's back, so no event expires the recommendation first.
        jdbc.update("update maintenance_schedule set active = false where organization_id = ?", organization);
        decide(manager, recommendation, "accept", "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PROBLEM_ALREADY_SOLVED"));
        assertThat(JsonPath.<String>read(read(recommendation), "$.status")).isEqualTo("PENDING_REVIEW");

        advance(Duration.ofDays(1));
        runAtNight();
        assertThat(JsonPath.<String>read(read(recommendation), "$.status")).isEqualTo("EXPIRED");
    }

    @Test
    void theInventoryManagerSeesOnlyStockAndTechniciansSeeNothing() throws Exception {
        String recommendation = overdue();
        assertThat(ids(storekeeper, "")).isEmpty();
        call(storekeeper, get(PATH + "/" + recommendation), null).andExpect(status().isNotFound());
        call(storekeeper, post(PATH + "/" + recommendation + "/accept"), "{\"version\":0}")
                .andExpect(status().isNotFound());
        call(storekeeper, post(PATH + "/" + recommendation + "/reject"), "{\"reason\":\"No\",\"version\":0}")
                .andExpect(status().isNotFound());
        call(storekeeper, get(PATH + "/summary"), null).andExpect(jsonPath("$.pending").value(0));

        for (String path : List.of("", "/summary", "/" + recommendation)) {
            call(technician, get(PATH + path), null).andExpect(status().isForbidden());
        }
        call(technician, post(PATH + "/" + recommendation + "/accept"), "{\"version\":0}")
                .andExpect(status().isForbidden());
        call(technician, post(PATH + "/" + recommendation + "/reject"), "{\"reason\":\"No\",\"version\":0}")
                .andExpect(status().isForbidden());
        call(manager, get(PATH + "/summary"), null).andExpect(jsonPath("$.pending").value(1))
                .andExpect(jsonPath("$.urgent").value(1)).andExpect(jsonPath("$.accepted").value(0))
                .andExpect(jsonPath("$.lastRunAt").isNotEmpty());
    }

    void correctiveOrders(int times) throws Exception {
        for (int i = 0; i < times; i++) {
            call(manager, post(ORDERS), """
                    {"equipmentId":"%s","type":"CORRECTIVE","title":"Fix leak","priority":"LOW"}""".formatted(press))
                    .andExpect(status().isCreated());
        }
    }

    int measure() {
        return TenantContext.callAs(organization, effectiveness::measureDue);
    }

    /** US-13.3 and US-13.4 from end to end. */
    @Test
    void repeatedCorrectiveWorkIsInvestigatedAndItsEffectConfirmedAfterNinetyDays() throws Exception {
        correctiveOrders(3);
        assertThat(runAtNight()).isTrue();
        String recommendation = only("?rule=REPEATED_CORRECTIVE");
        assertThat(JsonPath.<Object>read(read(recommendation), "$.effect")).isNull();

        String investigation = JsonPath.read(body(decide(manager, recommendation, "accept", "")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.actions[0].type").value("INVESTIGATION"))), "$.actions[0].targetId");
        call(manager, get(INVESTIGATIONS + "/" + investigation), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.trigger").value("RECOMMENDATION"))
                .andExpect(jsonPath("$.recommendationId").value(recommendation))
                .andExpect(jsonPath("$.equipment.id").value(press))
                .andExpect(jsonPath("$.subject").value("It needs corrective work again and again"))
                .andExpect(jsonPath("$.category").isEmpty())
                .andExpect(jsonPath("$.reports.length()").value(0));

        completeInvestigation(investigation);
        awaitStatus(recommendation, "COMPLETED");
        call(manager, get(PATH + "/" + recommendation), null)
                .andExpect(jsonPath("$.effect.dueOn").value("2027-02-01"))
                .andExpect(jsonPath("$.effect.suggested").isEmpty())
                .andExpect(jsonPath("$.mayConfirm").value(false));
        decide(manager, recommendation, "effectiveness", "\"outcome\":\"IMPROVED\",")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REVIEW_NOT_READY"));

        // The orders are still within 60 days, but from before the work: not recommended again.
        advance(Duration.ofDays(1));
        runAtNight();
        assertThat(ids(manager, "?status=PENDING_REVIEW")).isEmpty();

        advance(Duration.ofDays(89));
        assertThat(measure()).as("the 90th day is not over").isZero();
        advance(Duration.ofDays(1));
        assertThat(measure()).isOne();
        assertThat(measure()).as("measured once").isZero();
        call(manager, get(PATH + "/" + only("?toConfirm=true")), null)
                .andExpect(jsonPath("$.effect.before").value(3))
                .andExpect(jsonPath("$.effect.after").value(0))
                .andExpect(jsonPath("$.effect.afterPeriod.from").value("2026-11-03"))
                .andExpect(jsonPath("$.effect.afterPeriod.to").value("2027-01-31"))
                .andExpect(jsonPath("$.effect.suggested").value("IMPROVED"))
                .andExpect(jsonPath("$.effect.outcome").isEmpty())
                .andExpect(jsonPath("$.mayConfirm").value(true));
        call(manager, get(PATH + "/summary"), null).andExpect(jsonPath("$.toConfirm").value(1));

        String confirm = PATH + "/" + recommendation + "/effectiveness";
        call(technician, post(confirm), "{\"outcome\":\"IMPROVED\",\"version\":0}").andExpect(status().isForbidden());
        String stranger = logIn(testUsers.create(UUID.randomUUID(), "MAINTENANCE_MANAGER"));
        call(stranger, post(confirm), "{\"outcome\":\"IMPROVED\",\"version\":0}").andExpect(status().isNotFound());
        call(manager, post(confirm), "{\"version\":0}").andExpect(status().isBadRequest());

        // The manager decides, not the suggestion.
        decide(manager, recommendation, "effectiveness", "\"outcome\":\"NO_CHANGE\",\"note\":\"It stood still\",")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EFFECTIVENESS_REVIEWED"))
                .andExpect(jsonPath("$.effect.suggested").value("IMPROVED"))
                .andExpect(jsonPath("$.effect.outcome").value("NO_CHANGE"))
                .andExpect(jsonPath("$.effect.confirmationNote").value("It stood still"))
                .andExpect(jsonPath("$.effect.confirmedBy.id").value(managerAccount.getId().toString()))
                .andExpect(jsonPath("$.mayConfirm").value(false));
        decide(manager, recommendation, "effectiveness", "\"outcome\":\"IMPROVED\",")
                .andExpect(status().isConflict());
        assertThat(ids(manager, "?toConfirm=true")).isEmpty();
        assertThat(jdbc.queryForObject("""
                select count(*) from audit_log where organization_id = ? and actor_id = ?
                and changes -> 'status' ->> 'after' = 'EFFECTIVENESS_REVIEWED'""", Long.class, organization,
                managerAccount.getId())).isOne();
    }

    @Test
    void twoCorrectiveOrdersAreNotARecommendation() throws Exception {
        correctiveOrders(2);
        runAtNight();
        assertThat(ids(manager, "")).isEmpty();
    }

    /** A breakdown as history, from 10:00 UTC. */
    void breakdown(int number, String day, int hours) {
        UUID report = UUID.randomUUID();
        OffsetDateTime start = LocalDate.parse(day).atTime(10, 0).atOffset(ZoneOffset.UTC);
        jdbc.update("""
                insert into failure_report (id, created_at, updated_at, organization_id, number, equipment_id,
                    failed_at, symptoms, equipment_stopped, category, status, reported_severity, reported_impact,
                    reported_safety_risk, severity, production_impact, safety_risk, reported_by)
                values (?, now(), now(), ?, ?, ?::uuid, ?, 'Leak', true, 'HYDRAULIC', 'REPORTED', 3, 3, 2, 3, 3, 2, ?)""",
                report, organization, number, press, start, managerAccount.getId());
        jdbc.update("""
                insert into downtime_event (id, created_at, updated_at, organization_id, equipment_id, started_at,
                    ended_at, reason, production_impact, source, failure_report_id)
                values (gen_random_uuid(), now(), now(), ?, ?::uuid, ?, ?, 'BREAKDOWN', 'STOPPED', 'MANUAL', ?)""",
                organization, press, start, start.plusHours(hours), report);
    }

    /** Three breakdowns of an hour in the 90 days before, and six of three hours in the last 90 days. */
    void becomingWorse(Integer costLimit) {
        jdbc.update("""
                insert into organization_settings (id, created_at, updated_at, organization_id, time_zone, currency,
                    default_downtime_cost_per_hour, rec_monthly_downtime_cost_threshold)
                values (gen_random_uuid(), now(), now(), ?, 'UTC', 'USD', 150, ?)""", organization, costLimit);
        List<String> days = List.of("2026-05-12", "2026-06-16", "2026-07-14", "2026-08-11", "2026-08-25",
                "2026-09-15", "2026-10-06", "2026-10-13", "2026-10-20");
        for (int i = 0; i < days.size(); i++) {
            breakdown(1000 + i, days.get(i), i < 3 ? 1 : 3);
        }
    }

    @Test
    void failuresRepairsAndCostsAreRecommendedAndInvestigated() throws Exception {
        becomingWorse(1000);
        runAtNight();

        for (String rule : List.of("MTBF_DECLINING", "MTTR_INCREASING", "HIGH_DOWNTIME_COST")) {
            String recommendation = only("?rule=" + rule);
            String investigation = JsonPath.read(body(decide(manager, recommendation, "accept", "")
                    .andExpect(status().isOk())), "$.actions[0].targetId");
            call(manager, get(INVESTIGATIONS + "/" + investigation), null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.recommendationId").value(recommendation));
        }
        call(manager, get(PATH + "/" + only("?rule=MTTR_INCREASING")), null)
                .andExpect(jsonPath("$.summary").value("A repair took 3 hours on average in the last 90 days, "
                        + "200% longer than the 1 hour before."))
                .andExpect(jsonPath("$.evidence.records[0].type").value("FAILURE_REPORT"));
        call(manager, get(PATH + "/" + only("?rule=HIGH_DOWNTIME_COST")), null)
                .andExpect(jsonPath("$.summary").value("Its unplanned downtime in October 2026 cost 1,350.00 USD, "
                        + "the limit is 1,000.00 USD."));
        assertThat(JsonPath.<Integer>read(body(call(manager, get(INVESTIGATIONS + "?equipmentId=" + press), null)
                .andExpect(status().isOk())), "$.totalElements")).isGreaterThanOrEqualTo(3);
    }

    @Test
    void withoutACostLimitThatRuleIsOff() throws Exception {
        becomingWorse(null);
        runAtNight();
        assertThat(ids(manager, "?rule=HIGH_DOWNTIME_COST")).isEmpty();
        assertThat(ids(manager, "?rule=MTBF_DECLINING")).hasSize(1);
    }

    /** The tenant isolation of a record without a create endpoint. */
    @Test
    void anotherOrganizationsRecommendationsDoNotExist() throws Exception {
        String recommendation = overdue();
        String stranger = logIn(testUsers.create(UUID.randomUUID(), "MAINTENANCE_MANAGER"));

        assertThat(ids(stranger, "")).isEmpty();
        assertThat(ids(stranger, "?subjectId=" + press)).isEmpty();
        call(stranger, get(PATH + "/summary"), null).andExpect(jsonPath("$.pending").value(0));
        call(stranger, get(PATH + "/" + recommendation), null).andExpect(status().isNotFound());
        call(stranger, post(PATH + "/" + recommendation + "/accept"), "{\"version\":0}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        call(stranger, post(PATH + "/" + recommendation + "/reject"), "{\"reason\":\"Mine\",\"version\":0}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        assertThat(JsonPath.<String>read(read(recommendation), "$.status")).isEqualTo("PENDING_REVIEW");
    }

    @Test
    void theListSortsByUrgencyAndRefusesUnknownProperties() throws Exception {
        overdue();
        part(true, 5, 0);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(ids(manager, "")).hasSize(2));
        for (String query : List.of("", "?sort=priority,desc")) {
            assertThat(JsonPath.<List<String>>read(body(call(manager, get(PATH + query), null)),
                    "$.content[*].priority")).as(query).containsExactly("CRITICAL", "HIGH");
        }
        assertThat(ids(manager, "?priority=CRITICAL")).hasSize(1);
        call(manager, get(PATH + "?sort=actions.targetId"), null).andExpect(status().isBadRequest());
    }

    @Test
    void theDatabaseAllowsOneOpenRecommendationPerRuleAndSubject() throws Exception {
        String recommendation = overdue();
        assertThatThrownBy(() -> jdbc.update("""
                insert into recommendation (id, created_at, updated_at, organization_id, number, rule, subject_type,
                    subject_id, priority, summary, evidence, generated_at, evidence_updated_at)
                select gen_random_uuid(), created_at, updated_at, organization_id, 99, rule, subject_type, subject_id,
                    priority, summary, evidence, generated_at, evidence_updated_at
                from recommendation where id = ?::uuid""", recommendation))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_recommendation_organization_open");
    }
}
