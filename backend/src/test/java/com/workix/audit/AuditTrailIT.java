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
 * The audit trail through the API (US-14.1): logins and refused logins with their IP address and request id, status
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
        String roles = call(get("/api/v1/roles"), null).andReturn().getResponse().getContentAsString();
        List<String> technician = JsonPath.read(roles, "$.content[?(@.code == 'MAINTENANCE_TECHNICIAN')].id");
        String email = "tech-" + UUID.randomUUID() + "@example.com";
        call(post("/api/v1/users"), """
                {"email":"%s","fullName":"Tess Technician","password":"%s","roleIds":["%s"]}"""
                .formatted(email, IdentityTestSupport.PASSWORD, technician.getFirst()))
                .andExpect(status().isCreated());
        String login = IdentityTestSupport.login(mvc, email, IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(login, "$.accessToken");
    }
}
