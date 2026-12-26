package com.workix.audit;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.organization.OrganizationTestSupport;
import com.workix.organization.OrganizationTestSupport.Registered;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static com.workix.organization.OrganizationTestSupport.registerAndLogIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The audit trail through the API (US-14.1, US-14.2): logins and refused logins with their IP address and request id, status
 * changes with before and after, permission denials, who may read the log, and that one organization never sees
 * another's entries (the audit endpoints are exempt from {@code TenantIsolationIT}, which needs a create endpoint,
 * so the isolation is checked here).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class AuditTrailIT {

    static final String LOG = "/api/v1/audit-log";

    @Autowired
    MockMvc mvc;

    @Autowired
    com.workix.testsupport.MutableClock clock;

    Registered organization;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = registerAndLogIn(mvc);
    }

    ResultActions call(MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, organization.token(), request, body);
    }

    String entries(String query) throws Exception {
        return call(get(LOG + query), null).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    @Test
    void loginsAndRefusedLoginsAreRecordedWithIpAddressAndRequestId() throws Exception {
        mvc.perform(post("/api/v1/auth/login").header("X-Request-Id", "req-login-1")
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.7");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"wrong\"}".formatted(organization.administratorEmail())))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Request-Id", "req-login-1"));

        String failed = entries("?action=LOGIN_FAILED");
        assertThat(JsonPath.<Integer>read(failed, "$.totalElements")).isOne();
        assertThat(JsonPath.<String>read(failed, "$.content[0].entityType")).isEqualTo("USER");
        assertThat(JsonPath.<String>read(failed, "$.content[0].entityId"))
                .isEqualTo(organization.administratorId().toString());
        assertThat(JsonPath.<String>read(failed, "$.content[0].details.reason")).isEqualTo("WRONG_PASSWORD");
        assertThat(JsonPath.<String>read(failed, "$.content[0].ipAddress")).isEqualTo("203.0.113.7");
        assertThat(JsonPath.<String>read(failed, "$.content[0].requestId")).isEqualTo("req-login-1");
        assertThat(JsonPath.<String>read(failed, "$.content[0].occurredAt")).isEqualTo(T0.toString());

        String succeeded = entries("?action=LOGIN_SUCCEEDED&actorId=" + organization.administratorId());
        assertThat(JsonPath.<Integer>read(succeeded, "$.totalElements")).isOne();
    }

    @Test
    void aStatusChangeIsRecordedWithBeforeAndAfter() throws Exception {
        String press = id(call(post("/api/v1/equipment"),
                "{\"assetCode\":\"AUD-01\",\"name\":\"Press\",\"criticality\":\"HIGH\"}"));
        call(post("/api/v1/equipment/" + press + "/retire"), "{\"reason\":\"Scrapped\",\"version\":0}")
                .andExpect(status().isOk());

        call(get(LOG + "?entityType=equipment&entityId=" + press), null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].action").value("STATUS_CHANGED"))
                .andExpect(jsonPath("$.content[0].actorId").value(organization.administratorId().toString()))
                .andExpect(jsonPath("$.content[0].changes.status.before").value("RUNNING"))
                .andExpect(jsonPath("$.content[0].changes.status.after").value("RETIRED"))
                .andExpect(jsonPath("$.content[0].details.reason").value("Scrapped"))
                .andExpect(jsonPath("$.content[0].requestId").isNotEmpty());
    }

    @Test
    void permissionDenialsAreRecordedAndOnlyAuditorsReadTheLog() throws Exception {
        String technician = loggedInTechnician();

        OrganizationTestSupport.as(mvc, technician, get(LOG), null).andExpect(status().isForbidden());
        OrganizationTestSupport.as(mvc, technician, post("/api/v1/equipment"),
                        "{\"assetCode\":\"AUD-02\",\"name\":\"Press\",\"criticality\":\"HIGH\"}")
                .andExpect(status().isForbidden());

        call(get(LOG + "?action=PERMISSION_DENIED"), null)
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].details.path").value(hasItem("/api/v1/equipment")))
                .andExpect(jsonPath("$.content[*].details.path").value(hasItem(LOG)));
    }

    String equipment(String assetCode) throws Exception {
        return id(call(post("/api/v1/equipment"),
                "{\"assetCode\":\"%s\",\"name\":\"Press\",\"criticality\":\"HIGH\"}".formatted(assetCode))
                .andExpect(status().isCreated()));
    }

    /** A work order of the equipment; the administrator does not manage maintenance. */
    String workOrder(String manager, String equipmentId) throws Exception {
        return id(OrganizationTestSupport.as(mvc, manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Repair","priority":"HIGH"}""".formatted(equipmentId))
                .andExpect(status().isCreated()));
    }

    void cancel(String manager, String workOrder) throws Exception {
        String order = OrganizationTestSupport.as(mvc, manager, get("/api/v1/work-orders/" + workOrder), null)
                .andReturn().getResponse().getContentAsString();
        OrganizationTestSupport.as(mvc, manager, post("/api/v1/work-orders/" + workOrder + "/cancel"),
                "{\"reason\":\"Not needed\",\"version\":%s}".formatted(JsonPath.read(order, "$.version").toString()))
                .andExpect(status().isOk());
    }

    @Test
    void anItemIsFoundByWhatPeopleCallItWithAllItsEntries() throws Exception {
        String manager = loggedInAs("MAINTENANCE_MANAGER");
        String press = equipment("AUD-PRS-01");
        String order = workOrder(manager, press);
        String other = workOrder(manager, press);
        cancel(manager, order);

        // The cancellation itself does not carry the number; the order's first entry does.
        String found = entries("?item=wo-000001&size=100");
        assertThat(JsonPath.<List<String>>read(found, "$.content[*].action")).contains("CREATED", "STATUS_CHANGED");
        assertThat(JsonPath.<List<String>>read(found, "$.content[*].entityId")).containsOnly(order)
                .doesNotContain(other);
        assertThat(JsonPath.<List<String>>read(found, "$.content[*].entityName")).containsOnly("WO-000001");
        assertThat(JsonPath.<Integer>read(entries("?item=1&action=CREATED"), "$.totalElements")).isOne();
        assertThat(JsonPath.<Integer>read(entries("?item=FR-000001"), "$.totalElements")).isZero();

        assertThat(JsonPath.<Integer>read(entries("?item=nothing-like-it"), "$.totalElements")).isZero();
        assertThat(JsonPath.<Integer>read(entries("?item=%25"), "$.totalElements")).isZero();
    }

    @Test
    void equipmentIsFoundByPartOfItsAssetCode() throws Exception {
        String press = equipment("AUD-PRS-77");
        call(post("/api/v1/equipment/" + press + "/retire"), "{\"reason\":\"Scrapped\",\"version\":0}")
                .andExpect(status().isOk());

        call(get(LOG + "?item=prs-77"), null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].entityId").value(press))
                .andExpect(jsonPath("$.content[0].entityName").value("AUD-PRS-77"));
        call(get(LOG + "?item=" + "x".repeat(101)), null).andExpect(status().isBadRequest());
    }

    @Test
    void theFiltersNarrowTogetherAndThePagesFollowEachOther() throws Exception {
        String admin = "actorId=" + organization.administratorId();
        for (int i = 0; i < 3; i++) {
            String press = equipment("AUD-PG-" + i);
            clock.advance(java.time.Duration.ofMinutes(1));
            call(post("/api/v1/equipment/" + press + "/retire"), "{\"reason\":\"Scrapped\",\"version\":0}")
                    .andExpect(status().isOk());
        }
        String filter = "?" + admin + "&entityType=EQUIPMENT&action=STATUS_CHANGED&size=2";

        String first = entries(filter);
        String second = entries(filter + "&page=1");
        assertThat(JsonPath.<Integer>read(first, "$.totalElements")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(first, "$.totalPages")).isEqualTo(2);
        assertThat(JsonPath.<List<String>>read(first, "$.content[*].entityName"))
                .containsExactly("AUD-PG-2", "AUD-PG-1");
        assertThat(JsonPath.<List<String>>read(second, "$.content[*].entityName")).containsExactly("AUD-PG-0");

        // From is inclusive, to is exclusive: only the second change.
        String between = entries(filter + "&from=" + T0.plusSeconds(120) + "&to=" + T0.plusSeconds(180));
        assertThat(JsonPath.<List<String>>read(between, "$.content[*].entityName")).containsExactly("AUD-PG-1");
        assertThat(JsonPath.<Integer>read(entries("?entityType=EQUIPMENT&actorId=" + UUID.randomUUID()),
                "$.totalElements")).isZero();
    }

    @Test
    void factoryManagersReadTheLogWithNamesAndNobodyElseDoes() throws Exception {
        String factoryManager = loggedInAs("FACTORY_MANAGER");
        String page = OrganizationTestSupport.as(mvc, factoryManager, get(LOG + "?action=LOGIN_SUCCEEDED"), null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        // They may not manage users, so the names come with the entries.
        OrganizationTestSupport.as(mvc, factoryManager, get("/api/v1/users"), null)
                .andExpect(status().isForbidden());
        assertThat(JsonPath.<List<String>>read(page, "$.content[*].actorName")).contains("Tess Technician")
                .doesNotContainNull();
        assertThat(JsonPath.<List<String>>read(page, "$.content[*].entityName")).contains("Tess Technician");
        String actors = OrganizationTestSupport.as(mvc, factoryManager, get(LOG + "/actors"), null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(actors, "$[*].id"))
                .contains(organization.administratorId().toString()).hasSize(2);

        for (String role : List.of("MAINTENANCE_MANAGER", "MAINTENANCE_TECHNICIAN", "INVENTORY_MANAGER",
                "PRODUCTION_SUPERVISOR")) {
            String token = loggedInAs(role);
            OrganizationTestSupport.as(mvc, token, get(LOG), null).andExpect(status().isForbidden());
            OrganizationTestSupport.as(mvc, token, get(LOG + "/actors"), null).andExpect(status().isForbidden());
        }
    }

    @Test
    void anotherOrganizationNeverSeesTheEntries() throws Exception {
        String entry = JsonPath.read(entries("?action=LOGIN_SUCCEEDED"), "$.content[0].id");
        Registered other = registerAndLogIn(mvc);

        OrganizationTestSupport.as(mvc, other.token(), get(LOG + "/" + entry), null)
                .andExpect(status().isNotFound());
        String seen = OrganizationTestSupport.as(mvc, other.token(), get(LOG + "?size=100"), null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> actors = JsonPath.read(seen, "$.content[*].actorId");
        assertThat(actors).doesNotContain(organization.administratorId().toString());
        OrganizationTestSupport.as(mvc, other.token(), get(LOG + "/actors"), null)
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(other.administratorId().toString()));
        call(get(LOG + "/" + entry), null).andExpect(status().isOk());
    }

    @Test
    void theLogHasNoWayToChangeOrRemoveEntries() throws Exception {
        String entry = JsonPath.read(entries("?action=LOGIN_SUCCEEDED"), "$.content[0].id");

        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(LOG + "/" + entry), null)
                .andExpect(status().isMethodNotAllowed());
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(LOG + "/" + entry), "{}")
                .andExpect(status().isMethodNotAllowed());
    }

    private String loggedInTechnician() throws Exception {
        return loggedInAs("MAINTENANCE_TECHNICIAN");
    }

    private String loggedInAs(String roleCode) throws Exception {
        String roles = call(get("/api/v1/roles"), null).andReturn().getResponse().getContentAsString();
        List<String> role = JsonPath.read(roles, "$.content[?(@.code == '" + roleCode + "')].id");
        String email = "tech-" + UUID.randomUUID() + "@example.com";
        call(post("/api/v1/users"), """
                {"email":"%s","fullName":"Tess Technician","password":"%s","roleIds":["%s"]}"""
                .formatted(email, IdentityTestSupport.PASSWORD, role.getFirst()))
                .andExpect(status().isCreated());
        String login = IdentityTestSupport.login(mvc, email, IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(login, "$.accessToken");
    }
}
