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

import java.util.Arrays;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.PASSWORD;
import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.identity.IdentityTestSupport.login;
import static com.workix.identity.IdentityTestSupport.refresh;
import static com.workix.identity.IdentityTestSupport.refreshCookie;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Role management through the HTTP API (US-03.4): administrators create and edit roles by choosing permissions,
 * changes reach users at their next token refresh, standard roles and roles still in use cannot be deleted, and no
 * change may lock the organization out of its own administration.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class RoleManagementIT {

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
    void listsTheSixStandardRolesWithTheirUsers() throws Exception {
        as(adminToken, get("/api/v1/roles"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.content[*].code", containsInAnyOrder("SYSTEM_ADMIN", "FACTORY_MANAGER",
                        "MAINTENANCE_MANAGER", "MAINTENANCE_TECHNICIAN", "INVENTORY_MANAGER",
                        "PRODUCTION_SUPERVISOR")))
                .andExpect(jsonPath("$.content[?(@.code == 'SYSTEM_ADMIN')].userCount", hasItem(1)))
                .andExpect(jsonPath("$.content[?(@.code == 'SYSTEM_ADMIN')].standard", hasItem(true)));
    }

    @Test
    void createsARoleFromChosenPermissions() throws Exception {
        String id = id(as(adminToken, post("/api/v1/roles"), """
                {"name":"Shift Lead (Night)","description":"Runs the night shift",\
                "permissions":["WORK_ORDER_READ","BREAKDOWN_REPORT"]}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("SHIFT_LEAD_NIGHT"))
                .andExpect(jsonPath("$.standard").value(false))
                .andExpect(jsonPath("$.permissions", containsInAnyOrder("WORK_ORDER_READ", "BREAKDOWN_REPORT"))));

        as(adminToken, get("/api/v1/roles/" + id), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Shift Lead (Night)"));
        assertThat(events.stream(RoleChanged.class)).anyMatch(event ->
                event.roleId().toString().equals(id) && event.change() == RoleChanged.Change.CREATED);

        as(adminToken, post("/api/v1/roles"), """
                {"name":"shift lead (night)","permissions":[]}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_NAME_TAKEN"));
        as(adminToken, post("/api/v1/roles"), """
                {"name":"Bad","permissions":["NOT_A_PERMISSION"]}""")
                .andExpect(status().isBadRequest());
    }

    @Test
    void permissionChangesReachUsersAtTheirNextTokenRefresh() throws Exception {
        String roleId = id(as(adminToken, post("/api/v1/roles"), """
                {"name":"Viewer","permissions":["EQUIPMENT_READ"]}"""));
        UserAccount viewer = testUsers.create(organization);
        assignRoles(viewer, roleId);
        MockHttpServletResponse session = login(mvc, viewer.getEmail(), PASSWORD).andReturn().getResponse();

        as(adminToken, put("/api/v1/roles/" + roleId), """
                {"name":"Viewer","description":"Sees stock too","permissions":["EQUIPMENT_READ","INVENTORY_READ"],\
                "version":%d}""".formatted(roleVersion(roleId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userCount").value(1));

        refresh(mvc, refreshCookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.permissions", containsInAnyOrder("EQUIPMENT_READ", "INVENTORY_READ")));
        assertThat(events.stream(RoleChanged.class)).anyMatch(event -> event.change() == RoleChanged.Change.UPDATED
                && event.newPermissions().contains(Permission.INVENTORY_READ)
                && !event.previousPermissions().contains(Permission.INVENTORY_READ));
    }

    @Test
    void standardRolesCanBeEditedButNotDeleted() throws Exception {
        String supervisor = roleId("PRODUCTION_SUPERVISOR");

        as(adminToken, put("/api/v1/roles/" + supervisor), """
                {"name":"Line Supervisor","description":"Reports breakdowns",\
                "permissions":["BREAKDOWN_REPORT","ORGANIZATION_READ"],"version":%d}"""
                .formatted(roleVersion(supervisor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("PRODUCTION_SUPERVISOR"))
                .andExpect(jsonPath("$.name").value("Line Supervisor"));

        as(adminToken, delete("/api/v1/roles/" + supervisor), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("STANDARD_ROLE_NOT_DELETABLE"));
    }

    @Test
    void aRoleCanOnlyBeDeletedOnceNobodyHoldsIt() throws Exception {
        String roleId = id(as(adminToken, post("/api/v1/roles"), """
                {"name":"Temporary","permissions":["EQUIPMENT_READ"]}"""));
        UserAccount holder = testUsers.create(organization);
        assignRoles(holder, roleId);
        testUsers.disable(holder.getId());

        as(adminToken, delete("/api/v1/roles/" + roleId), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ROLE_IN_USE"));

        assignRoles(holder);
        as(adminToken, delete("/api/v1/roles/" + roleId), null).andExpect(status().isNoContent());
        as(adminToken, get("/api/v1/roles/" + roleId), null).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from role_permission where role_id = ?::uuid", Long.class,
                roleId)).isZero();
    }

    @Test
    void administratorsCannotTakeAwayTheLastWayToManageAccess() throws Exception {
        String systemAdmin = roleId("SYSTEM_ADMIN");
        String withoutRoleManage = """
                {"name":"System Administrator","description":"","permissions":["USER_MANAGE","ORGANIZATION_MANAGE"],\
                "version":%d}""";

        as(adminToken, put("/api/v1/roles/" + systemAdmin), withoutRoleManage.formatted(roleVersion(systemAdmin)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("LAST_ADMINISTRATOR"));
        assertThat(jdbc.queryForList("select permission_code from role_permission where role_id = ?::uuid",
                String.class, systemAdmin)).contains("ROLE_MANAGE");

        // Once another active user can manage roles and users, the change is allowed.
        String accessManager = id(as(adminToken, post("/api/v1/roles"), """
                {"name":"Access Manager","permissions":["USER_MANAGE","ROLE_MANAGE"]}"""));
        assignRoles(testUsers.create(organization), accessManager);
        as(adminToken, put("/api/v1/roles/" + systemAdmin), withoutRoleManage.formatted(roleVersion(systemAdmin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions", not(hasItem("ROLE_MANAGE"))));
    }

    @Test
    void userManagersMayReadRolesToAssignThemButNotChangeThem() throws Exception {
        String hrRole = id(as(adminToken, post("/api/v1/roles"), """
                {"name":"HR","permissions":["USER_MANAGE"]}"""));
        UserAccount hr = testUsers.create(organization);
        assignRoles(hr, hrRole);
        String hrToken = accessToken(login(mvc, hr.getEmail(), PASSWORD));

        as(hrToken, get("/api/v1/roles"), null).andExpect(status().isOk());
        as(hrToken, post("/api/v1/roles"), """
                {"name":"Sneaky","permissions":["ROLE_MANAGE"]}""")
                .andExpect(status().isForbidden());
        as(hrToken, get("/api/v1/permissions"), null).andExpect(status().isForbidden());
    }

    @Test
    void listsEveryPermissionWithItsDescription() throws Exception {
        as(adminToken, get("/api/v1/permissions"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(Permission.values().length))
                .andExpect(jsonPath("$[*].code", containsInAnyOrder(
                        Arrays.stream(Permission.values()).map(Permission::name).toArray())))
                .andExpect(jsonPath("$[?(@.code == 'ORGANIZATION_READ')].description",
                        hasItem("View organization structure and settings")));
    }

    /** Replaces the user's roles through the API, as the administrator would. */
    private void assignRoles(UserAccount user, String... roleIds) throws Exception {
        long version = jdbc.queryForObject("select version from app_user where id = ?", Long.class, user.getId());
        as(adminToken, put("/api/v1/users/" + user.getId()), """
                {"email":"%s","fullName":"%s","roleIds":[%s],"version":%d}""".formatted(user.getEmail(),
                user.getFullName(), String.join(",", Arrays.stream(roleIds).map(id -> "\"" + id + "\"").toList()),
                version))
                .andExpect(status().isOk());
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private String roleId(String code) {
        return jdbc.queryForObject("select id from role where organization_id = ? and code = ?", UUID.class,
                organization, code).toString();
    }

    private long roleVersion(String roleId) {
        return jdbc.queryForObject("select version from role where id = ?::uuid", Long.class, roleId);
    }

    private static String id(ResultActions created) throws Exception {
        return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private static String accessToken(ResultActions login) throws Exception {
        return JsonPath.read(login.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
    }
}
