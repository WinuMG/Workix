package com.workix.organization;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport.Registered;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.ADMIN_PASSWORD;
import static com.workix.organization.OrganizationTestSupport.as;
import static com.workix.organization.OrganizationTestSupport.id;
import static com.workix.organization.OrganizationTestSupport.register;
import static com.workix.organization.OrganizationTestSupport.registerAndLogIn;
import static com.workix.organization.OrganizationTestSupport.registrationBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Registering a new organization (US-03.4, sub-tasks 03.4.1 and 03.4.4): factory details, time zone and currency,
 * its own six standard roles and its first System Administrator, and no view of any other organization's data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class OrganizationRegistrationIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        clock.set(T0);
    }

    @Test
    void registersTheOrganizationWithItsFirstAdministrator() throws Exception {
        String email = "founder-" + UUID.randomUUID() + "@example.com";
        String created = register(mvc, registrationBody("Lanka Textiles", email))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Lanka Textiles"))
                .andReturn().getResponse().getContentAsString();
        UUID organizationId = UUID.fromString(JsonPath.read(created, "$.organizationId"));

        String login = IdentityTestSupport.login(mvc, email, ADMIN_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.organizationId").value(organizationId.toString()))
                .andExpect(jsonPath("$.user.roles[0]").value("SYSTEM_ADMIN"))
                .andExpect(jsonPath("$.user.permissions", hasItems("USER_MANAGE", "ROLE_MANAGE",
                        "ORGANIZATION_MANAGE", "ORGANIZATION_READ")))
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(login, "$.accessToken");

        as(mvc, token, get("/api/v1/organization"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(organizationId.toString()))
                .andExpect(jsonPath("$.details.name").value("Lanka Textiles"))
                .andExpect(jsonPath("$.details.city").value("Colombo"));
        as(mvc, token, get("/api/v1/settings"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.timeZone").value("Asia/Colombo"))
                .andExpect(jsonPath("$.settings.currency").value("LKR"))
                .andExpect(jsonPath("$.settings.priorityWeights.safety").value(0.25))
                .andExpect(jsonPath("$.settings.repeatFailureThreshold").value(3))
                .andExpect(jsonPath("$.settings.pmLeadTimeDays").value(7));
        as(mvc, token, get("/api/v1/roles"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].code", containsInAnyOrder("SYSTEM_ADMIN", "FACTORY_MANAGER",
                        "MAINTENANCE_MANAGER", "MAINTENANCE_TECHNICIAN", "INVENTORY_MANAGER",
                        "PRODUCTION_SUPERVISOR")));
    }

    @Test
    void aNewOrganizationCannotSeeAnyOtherOrganizationsData() throws Exception {
        // Organization A, with its own users, roles, departments and locations.
        Registered a = registerAndLogIn(mvc);
        UserAccount technicianOfA = testUsers.create(a.organizationId(), "MAINTENANCE_TECHNICIAN");
        String departmentOfA = id(as(mvc, a.token(), post("/api/v1/departments"), "{\"name\":\"Weaving\"}")
                .andExpect(status().isCreated()));
        String siteOfA = id(as(mvc, a.token(), post("/api/v1/locations"), "{\"type\":\"SITE\",\"name\":\"Mill\"}")
                .andExpect(status().isCreated()));
        List<String> rolesOfA = JsonPath.read(as(mvc, a.token(), get("/api/v1/roles"), null)
                .andReturn().getResponse().getContentAsString(), "$.content[*].id");

        Registered b = registerAndLogIn(mvc);

        as(mvc, b.token(), get("/api/v1/users"), null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(b.administratorId().toString()));
        List<String> rolesOfB = JsonPath.read(as(mvc, b.token(), get("/api/v1/roles"), null)
                .andReturn().getResponse().getContentAsString(), "$.content[*].id");
        assertThat(rolesOfB).hasSize(6).doesNotContainAnyElementsOf(rolesOfA);
        as(mvc, b.token(), get("/api/v1/departments"), null).andExpect(jsonPath("$.totalElements").value(0));
        as(mvc, b.token(), get("/api/v1/locations/tree"), null).andExpect(jsonPath("$.length()").value(0));
        as(mvc, b.token(), get("/api/v1/organization"), null)
                .andExpect(jsonPath("$.id").value(b.organizationId().toString()));

        for (String path : List.of("/api/v1/users/" + technicianOfA.getId(), "/api/v1/users/" + a.administratorId(),
                "/api/v1/roles/" + rolesOfA.getFirst(), "/api/v1/departments/" + departmentOfA,
                "/api/v1/locations/" + siteOfA)) {
            as(mvc, b.token(), get(path), null)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
    }

    @Test
    void anEmailThatIsAlreadyUsedLeavesNothingBehind() throws Exception {
        UserAccount existing = testUsers.create(UUID.randomUUID(), "MAINTENANCE_TECHNICIAN");
        String name = "Duplicate " + UUID.randomUUID();

        register(mvc, registrationBody(name, existing.getEmail()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_IN_USE"));

        assertThat(jdbc.queryForObject("select count(*) from organization where name = ?", Long.class, name))
                .isZero();
    }

    @Test
    void rejectsInvalidRegistrations() throws Exception {
        register(mvc, """
                {"organization":{"name":""},"timeZone":"Mars/Olympus","currency":"XYZ",\
                "administrator":{"fullName":"A","email":"nope","password":"short"}}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItems("organization.name", "timeZone", "currency",
                        "administrator.email", "administrator.password")));
    }

    @Test
    void theClientCannotChooseTheOrganizationId() throws Exception {
        UUID chosen = UUID.randomUUID();
        String body = registrationBody("Chooser", "chooser-" + UUID.randomUUID() + "@example.com")
                .replaceFirst("\\{", "{\"organizationId\":\"" + chosen + "\",");

        String created = register(mvc, body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(created, "$.organizationId")).isNotEqualTo(chosen.toString());
    }

    @Test
    void registrationNeedsNoLogin() throws Exception {
        register(mvc, registrationBody("Open", "open-" + UUID.randomUUID() + "@example.com"))
                .andExpect(status().isCreated());
        // Every other organization endpoint still needs a token.
        mvc.perform(get("/api/v1/settings")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }
}
