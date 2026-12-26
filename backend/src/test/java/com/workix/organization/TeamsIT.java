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
import static com.workix.organization.OrganizationTestSupport.registerAndLogIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Maintenance teams, their members and the department of an employee, through the API (US-03.3). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class TeamsIT {

    private static final String TEAMS = "/api/v1/teams";
    private static final String EMPLOYEES = "/api/v1/employees";

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers users;

    @Autowired
    JdbcTemplate jdbc;

    Registered organization;
    UserAccount technician;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = registerAndLogIn(mvc);
        technician = users.create(organization.organizationId(), "MAINTENANCE_TECHNICIAN");
    }

    ResultActions call(MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, organization.token(), request, body);
    }

    @Test
    void createsEditsAndDeactivatesATeam() throws Exception {
        String id = id(call(post(TEAMS), "{\"name\":\" Press team \",\"description\":\"Night shift\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Press team"))
                .andExpect(jsonPath("$.memberCount").value(0))
                .andExpect(jsonPath("$.active").value(true)));
        call(post(TEAMS), "{\"name\":\"PRESS TEAM\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_NAME_TAKEN"));
        call(post(TEAMS), "{\"name\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));

        call(put(TEAMS + "/" + id), "{\"name\":\"Press crew\",\"version\":0}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Press crew"))
                .andExpect(jsonPath("$.description").doesNotExist());
        call(put(TEAMS + "/" + id), "{\"name\":\"Too late\",\"version\":0}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));

        call(post(TEAMS + "/" + id + "/deactivate"), null).andExpect(jsonPath("$.active").value(false));
        call(get(TEAMS).param("active", "true"), null).andExpect(jsonPath("$.totalElements").value(0));
        call(post(TEAMS + "/" + id + "/members"), member(technician))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("TEAM_INACTIVE"));
        call(post(TEAMS + "/" + id + "/activate"), null).andExpect(jsonPath("$.active").value(true));

        assertThat(actions(UUID.fromString(id)))
                .containsExactlyInAnyOrder("TEAM_CREATED", "TEAM_UPDATED", "TEAM_DEACTIVATED",
                        "TEAM_ACTIVATED");
    }

    @Test
    void anEmployeeCanBeInSeveralTeamsButOnceInEach() throws Exception {
        String press = team("Press team");
        String electrical = team("Electrical team");
        call(post(TEAMS + "/" + press + "/members"), member(technician))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.employee.fullName").value(technician.getFullName()))
                .andExpect(jsonPath("$.addedBy.id").value(organization.administratorId().toString()))
                .andExpect(jsonPath("$.leftAt").doesNotExist());
        call(post(TEAMS + "/" + electrical + "/members"), member(technician)).andExpect(status().isCreated());

        call(post(TEAMS + "/" + press + "/members"), member(technician))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_TEAM_MEMBER"));

        call(get(TEAMS), null).andExpect(jsonPath("$.content[*].memberCount", contains(1, 1)));
        call(get(EMPLOYEES + "/" + technician.getId()), null)
                .andExpect(jsonPath("$.teams[*].name", contains("Electrical team", "Press team")));
        call(get(EMPLOYEES).param("teamId", press), null)
                .andExpect(jsonPath("$.content[*].id", contains(technician.getId().toString())));
    }

    @Test
    void removingAndAddingAgainKeepsTheHistory() throws Exception {
        String press = team("Press team");
        String member = "/members/" + technician.getId();
        call(post(TEAMS + "/" + press + "/members"), member(technician)).andExpect(status().isCreated());
        clock.advance(Duration.ofDays(30));
        // The first access token has expired by now.
        organization = loggedInAgain();
        call(delete(TEAMS + "/" + press + member), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.joinedAt").value("2026-11-02T08:00:00Z"))
                .andExpect(jsonPath("$.leftAt").value("2026-12-02T08:00:00Z"))
                .andExpect(jsonPath("$.removedBy.id").value(organization.administratorId().toString()));
        call(delete(TEAMS + "/" + press + member), null).andExpect(status().isNotFound());
        call(get(TEAMS + "/" + press + "/members").param("current", "true"), null)
                .andExpect(jsonPath("$.content", empty()));

        call(post(TEAMS + "/" + press + "/members"), member(technician)).andExpect(status().isCreated());

        call(get(TEAMS + "/" + press + "/members"), null)
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].leftAt").doesNotExist())
                .andExpect(jsonPath("$.content[1].joinedAt").value("2026-11-02T08:00:00Z"))
                .andExpect(jsonPath("$.content[1].leftAt").value("2026-12-02T08:00:00Z"));
        call(get(TEAMS + "/" + press + "/members").param("current", "false"), null)
                .andExpect(jsonPath("$.totalElements").value(1));
        assertThat(actions(UUID.fromString(press))).containsExactlyInAnyOrder("TEAM_CREATED", "TEAM_MEMBER_ADDED",
                "TEAM_MEMBER_REMOVED", "TEAM_MEMBER_ADDED");
    }

    @Test
    void anEmployeeWorksInOneDepartmentAtATimeAndItsHistoryIsKept() throws Exception {
        String press = department("Press shop");
        String paint = department("Paint shop");
        String path = EMPLOYEES + "/" + technician.getId();
        call(put(path + "/department"), "{\"departmentId\":\"" + press + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.department.name").value("Press shop"));
        clock.advance(Duration.ofMinutes(5));
        call(put(path + "/department"), "{\"departmentId\":\"" + paint + "\"}")
                .andExpect(jsonPath("$.department.name").value("Paint shop"));
        call(get(EMPLOYEES).param("departmentId", press), null).andExpect(jsonPath("$.totalElements").value(0));
        call(get(EMPLOYEES).param("departmentId", paint), null).andExpect(jsonPath("$.totalElements").value(1));

        String team = team("Paint crew");
        call(post(TEAMS + "/" + team + "/members"), member(technician)).andExpect(status().isCreated());
        call(get(path + "/assignments"), null)
                .andExpect(jsonPath("$[*].target.name", contains("Paint crew", "Paint shop", "Press shop")))
                .andExpect(jsonPath("$[*].kind", contains("TEAM", "DEPARTMENT", "DEPARTMENT")))
                .andExpect(jsonPath("$[2].leftAt").value("2026-11-02T08:05:00Z"));

        call(put(path + "/department"), "{\"departmentId\":null}")
                .andExpect(jsonPath("$.department").doesNotExist());
        assertThat(actions(technician.getId()))
                .containsExactly("DEPARTMENT_CHANGED", "DEPARTMENT_CHANGED", "DEPARTMENT_CHANGED");
    }

    @Test
    void onlyExistingActiveEmployeesAndDepartmentsCanBeUsed() throws Exception {
        String press = team("Press team");
        String unknown = "{\"%s\":\"" + UUID.randomUUID() + "\"}";
        call(post(TEAMS + "/" + press + "/members"), unknown.formatted("userId"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_NOT_FOUND"));
        String path = EMPLOYEES + "/" + technician.getId() + "/department";
        call(put(path), unknown.formatted("departmentId"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
        String closed = department("Closed shop");
        call(post("/api/v1/departments/" + closed + "/deactivate"), null).andExpect(status().isOk());
        call(put(path), "{\"departmentId\":\"" + closed + "\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_INACTIVE"));

        users.disable(technician.getId());
        call(post(TEAMS + "/" + press + "/members"), member(technician))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_INACTIVE"));
        call(put(path), "{\"departmentId\":\"" + department("Open shop") + "\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_INACTIVE"));
    }

    @Test
    void searchesEmployeesPageByPage() throws Exception {
        call(get(EMPLOYEES).param("q", technician.getEmail()), null)
                .andExpect(jsonPath("$.content[*].id", contains(technician.getId().toString())));
        call(get(EMPLOYEES).param("size", "1").param("page", "1"), null)
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(1));
        call(get(EMPLOYEES), null).andExpect(jsonPath("$.content[*].id", containsInAnyOrder(
                technician.getId().toString(), organization.administratorId().toString())));
    }

    /** Teams are shown to everyone in the organization; only administrators change them. */
    @Test
    void othersCanSeeTeamsButNotChangeThem() throws Exception {
        String press = team("Press team");
        String token = tokenOf(technician);
        OrganizationTestSupport.as(mvc, token, get(TEAMS + "/" + press + "/members"), null)
                .andExpect(status().isOk());
        OrganizationTestSupport.as(mvc, token, post(TEAMS), "{\"name\":\"Mine\"}").andExpect(status().isForbidden());
        OrganizationTestSupport.as(mvc, token, post(TEAMS + "/" + press + "/members"), member(technician))
                .andExpect(status().isForbidden());
        OrganizationTestSupport.as(mvc, token, get(EMPLOYEES), null).andExpect(status().isForbidden());
    }

    /** Two requests at the same time cannot get past the checks: the database allows one current row. */
    @Test
    void theDatabaseAllowsOneCurrentMembershipPerTeam() throws Exception {
        UUID press = UUID.fromString(team("Press team"));
        call(post(TEAMS + "/" + press + "/members"), member(technician)).andExpect(status().isCreated());

        assertThatThrownBy(() -> jdbc.update("""
                insert into team_member (id, created_at, updated_at, organization_id, team_id, user_id, joined_at)
                values (?, now(), now(), ?, ?, ?, now())""", UUID.randomUUID(), organization.organizationId(), press,
                technician.getId())).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_team_member_current");
    }

    private String team(String name) throws Exception {
        return id(call(post(TEAMS), "{\"name\":\"" + name + "\"}").andExpect(status().isCreated()));
    }

    private String department(String name) throws Exception {
        return id(call(post("/api/v1/departments"), "{\"name\":\"" + name + "\"}").andExpect(status().isCreated()));
    }

    private static String member(UserAccount user) {
        return "{\"userId\":\"" + user.getId() + "\"}";
    }

    private Registered loggedInAgain() throws Exception {
        return new Registered(organization.organizationId(), organization.administratorId(),
                organization.administratorEmail(),
                token(organization.administratorEmail(), OrganizationTestSupport.ADMIN_PASSWORD));
    }

    private String tokenOf(UserAccount user) throws Exception {
        return token(user.getEmail(), IdentityTestSupport.PASSWORD);
    }

    private String token(String email, String password) throws Exception {
        return JsonPath.read(IdentityTestSupport.login(mvc, email, password)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    /** In no particular order: the test clock stands still between the calls. */
    private List<String> actions(UUID entityId) {
        return jdbc.queryForList("select action from audit_log where organization_id = ? and entity_id = ? "
                + "order by created_at", String.class, organization.organizationId(), entityId);
    }
}
