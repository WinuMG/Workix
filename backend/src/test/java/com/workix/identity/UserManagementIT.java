package com.workix.identity;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.PASSWORD;
import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.identity.IdentityTestSupport.login;
import static com.workix.identity.IdentityTestSupport.refresh;
import static com.workix.identity.IdentityTestSupport.refreshCookie;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * User management through the HTTP API (US-03.1): create, edit, list, assign roles, deactivate and activate. Users
 * are never deleted, emails are unique, passwords are never returned, and deactivation ends every session.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class UserManagementIT {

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
    UserAccount admin;
    String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        admin = testUsers.create(organization, "SYSTEM_ADMIN");
        adminToken = accessToken(login(mvc, admin.getEmail(), PASSWORD));
    }

    @Test
    void createsAUserWithRolesAndNeverReturnsThePassword() throws Exception {
        String technician = roleId("MAINTENANCE_TECHNICIAN");

        MockHttpServletResponse created = asAdmin(post("/api/v1/users"), """
                {"email":"New.Tech@Example.com","fullName":"New Technician","password":"Another-Horse-42",\
                "roleIds":["%s"]}""".formatted(technician))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("new.tech@example.com"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.roles[0].code").value("MAINTENANCE_TECHNICIAN"))
                .andReturn().getResponse();

        assertThat(created.getContentAsString()).doesNotContainIgnoringCase("password")
                .doesNotContain("Another-Horse-42");
        login(mvc, "new.tech@example.com", "Another-Horse-42")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.permissions", hasItem("WORK_ORDER_EXECUTE")));
        assertThat(events.stream(UserRolesChanged.class))
                .anyMatch(event -> event.newRoles().contains("MAINTENANCE_TECHNICIAN")
                        && event.organizationId().equals(organization));
    }

    @Test
    void emailsAreUniqueAcrossAllOrganizations() throws Exception {
        UserAccount elsewhere = testUsers.create(UUID.randomUUID(), "MAINTENANCE_TECHNICIAN");

        asAdmin(post("/api/v1/users"), newUser(elsewhere.getEmail().toUpperCase()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_IN_USE"));
        asAdmin(post("/api/v1/users"), newUser(admin.getEmail()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_IN_USE"));
    }

    @Test
    void rejectsInvalidInput() throws Exception {
        asAdmin(post("/api/v1/users"), """
                {"email":"not-an-email","fullName":"","password":"short","roleIds":[]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("fullName")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")));
        asAdmin(post("/api/v1/users"), """
                {"email":"x-%s@example.com","fullName":"X","password":"Correct-Horse-9","roleIds":["%s"]}"""
                .formatted(UUID.randomUUID(), UUID.randomUUID()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ROLE_NOT_FOUND"));
    }

    @Test
    void newRolesTakeEffectAtTheNextTokenRefresh() throws Exception {
        UserAccount user = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        MockHttpServletResponse session = login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse();

        asAdmin(put("/api/v1/users/" + user.getId()), """
                {"email":"%s","fullName":"Moved To Stores","roleIds":["%s"],"version":%d}"""
                .formatted(user.getEmail(), roleId("INVENTORY_MANAGER"), version(user.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Moved To Stores"))
                .andExpect(jsonPath("$.roles[0].code").value("INVENTORY_MANAGER"));

        refresh(mvc, refreshCookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.roles[0]").value("INVENTORY_MANAGER"))
                .andExpect(jsonPath("$.user.permissions", hasItem("INVENTORY_MANAGE")))
                .andExpect(jsonPath("$.user.permissions", not(hasItem("WORK_ORDER_EXECUTE"))));
    }

    @Test
    void editsBasedOnAnOldVersionAreRejected() throws Exception {
        UserAccount user = testUsers.create(organization);
        long current = version(user.getId());
        String body = """
                {"email":"%s","fullName":"First edit","roleIds":[],"version":%d}"""
                .formatted(user.getEmail(), current);

        asAdmin(put("/api/v1/users/" + user.getId()), body).andExpect(status().isOk());
        asAdmin(put("/api/v1/users/" + user.getId()), body.replace("First edit", "Second edit"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void deactivationEndsEverySessionAndBlocksLogin() throws Exception {
        UserAccount user = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        String laptop = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());
        String tablet = refreshCookie(login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse());

        asAdmin(post("/api/v1/users/" + user.getId() + "/deactivate"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        refresh(mvc, laptop).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        refresh(mvc, tablet).andExpect(status().isUnauthorized());
        login(mvc, user.getEmail(), PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        assertThat(jdbc.queryForObject(
                "select count(*) from refresh_token where user_id = ? and revoked_at is null", Long.class,
                user.getId())).isZero();
        assertThat(events.stream(UserDeactivated.class))
                .anyMatch(event -> event.userId().equals(user.getId()) && event.deactivatedBy().equals(admin.getId()));

        asAdmin(post("/api/v1/users/" + user.getId() + "/activate"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
        login(mvc, user.getEmail(), PASSWORD).andExpect(status().isOk());
    }

    @Test
    void usersAreNeverDeleted() throws Exception {
        UserAccount user = testUsers.create(organization);

        mvc.perform(delete("/api/v1/users/" + user.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    void administratorsCannotDeactivateThemselves() throws Exception {
        asAdmin(post("/api/v1/users/" + admin.getId() + "/deactivate"), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CANNOT_DEACTIVATE_YOURSELF"));
    }

    @Test
    void theLastAdministratorCannotGiveUpTheirAdministratorRole() throws Exception {
        asAdmin(put("/api/v1/users/" + admin.getId()), """
                {"email":"%s","fullName":"Former Admin","roleIds":["%s"],"version":%d}"""
                .formatted(admin.getEmail(), roleId("MAINTENANCE_TECHNICIAN"), version(admin.getId())))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("LAST_ADMINISTRATOR"));

        // With a second administrator it is allowed.
        testUsers.create(organization, "SYSTEM_ADMIN");
        asAdmin(put("/api/v1/users/" + admin.getId()), """
                {"email":"%s","fullName":"Former Admin","roleIds":["%s"],"version":%d}"""
                .formatted(admin.getEmail(), roleId("MAINTENANCE_TECHNICIAN"), version(admin.getId())))
                .andExpect(status().isOk());
    }

    @Test
    void listsAndFiltersUsersOfTheOrganizationOnly() throws Exception {
        UserAccount technician = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        UserAccount inactive = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        testUsers.disable(inactive.getId());
        UserAccount elsewhere = testUsers.create(UUID.randomUUID(), "MAINTENANCE_TECHNICIAN");

        List<String> all = ids(asAdmin(get("/api/v1/users"), null));
        assertThat(all).contains(admin.getId().toString(), technician.getId().toString(),
                inactive.getId().toString()).doesNotContain(elsewhere.getId().toString());

        assertThat(ids(asAdmin(get("/api/v1/users").param("active", "false"), null)))
                .containsExactly(inactive.getId().toString());
        assertThat(ids(asAdmin(get("/api/v1/users").param("roleId", roleId("SYSTEM_ADMIN")), null)))
                .containsExactly(admin.getId().toString());
        assertThat(ids(asAdmin(get("/api/v1/users").param("q", technician.getEmail().substring(5, 20)), null)))
                .containsExactly(technician.getId().toString());
    }

    @Test
    void onlyUserManagersMayManageUsers() throws Exception {
        UserAccount technician = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        String token = accessToken(login(mvc, technician.getEmail(), PASSWORD));

        mvc.perform(get("/api/v1/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    private String newUser(String email) {
        return """
                {"email":"%s","fullName":"Someone","password":"Correct-Horse-9","roleIds":[]}""".formatted(email);
    }

    private ResultActions asAdmin(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private String roleId(String code) {
        return jdbc.queryForObject("select id from role where organization_id = ? and code = ?", UUID.class,
                organization, code).toString();
    }

    private long version(UUID userId) {
        return jdbc.queryForObject("select version from app_user where id = ?", Long.class, userId);
    }

    private static List<String> ids(ResultActions list) throws Exception {
        return JsonPath.read(list.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.content[*].id");
    }

    private static String accessToken(ResultActions login) throws Exception {
        return JsonPath.read(login.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
    }
}
