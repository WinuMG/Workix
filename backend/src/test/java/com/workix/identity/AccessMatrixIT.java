package com.workix.identity;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.workix.identity.IdentityTestSupport.PASSWORD;
import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.identity.IdentityTestSupport.login;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every standard role can do exactly what the access matrix allows, no more and no less (US-02.2, sub-task
 * 02.2.3).
 * <p>
 * The expected matrix is {@code src/test/resources/access-matrix.csv} (also documented in
 * {@code docs/access-matrix.md}). When roles are meant to change, update the migration, the CSV and the doc
 * together.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class AccessMatrixIT {

    static final Map<String, Set<Permission>> MATRIX = readMatrix();

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void resetClock() {
        clock.set(T0);
    }

    @Test
    void databaseKnowsExactlyThePermissionsInTheCode() {
        List<String> codes = jdbc.queryForList("select code from permission", String.class);

        assertThat(codes).containsExactlyInAnyOrderElementsOf(
                Arrays.stream(Permission.values()).map(Permission::name).toList());
    }

    @Test
    void matrixCoversEveryPermission() {
        assertThat(readPermissionRows()).containsExactlyInAnyOrder(Permission.values());
    }

    @Test
    void thereAreExactlySixStandardRoles() {
        assertThat(jdbc.queryForList("select code from standard_role", String.class))
                .containsExactlyInAnyOrderElementsOf(MATRIX.keySet());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("roles")
    void standardRoleGrantsExactlyTheMatrixPermissions(String role) {
        List<String> granted = jdbc.queryForList(
                "select permission_code from standard_role_permission where role_code = ?", String.class, role);

        assertThat(granted).as("permissions of %s", role)
                .containsExactlyInAnyOrderElementsOf(MATRIX.get(role).stream().map(Permission::name).toList());
    }

    /** A new organization's copy of the standard roles follows the matrix too. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("roles")
    void organizationsCopyOfTheRoleGrantsExactlyTheMatrixPermissions(String role) {
        UserAccount user = testUsers.create(role);
        List<String> granted = jdbc.queryForList("""
                select rp.permission_code from role_permission rp join role r on r.id = rp.role_id
                where r.organization_id = ? and r.code = ? and r.standard""",
                String.class, user.getOrganizationId(), role);

        assertThat(granted).as("permissions of %s", role)
                .containsExactlyInAnyOrderElementsOf(MATRIX.get(role).stream().map(Permission::name).toList());
        assertThat(jdbc.queryForList("select code from role where organization_id = ?", String.class,
                user.getOrganizationId())).containsExactlyInAnyOrderElementsOf(MATRIX.keySet());
    }

    /** End to end: log in as the role, then call an endpoint protected by each permission. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("roles")
    void loggedInUserCanUseOnlyTheMatrixPermissions(String role) throws Exception {
        String token = loginAs(role);
        Set<Permission> allowed = MATRIX.get(role);

        List<String> mismatches = new ArrayList<>();
        for (Permission permission : Permission.values()) {
            int status = mvc.perform(get("/api/v1/test/permission-probe/" + permission.name())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andReturn().getResponse().getStatus();
            int expected = allowed.contains(permission) ? 200 : 403;
            if (status != expected) {
                mismatches.add(permission + ": expected " + expected + " but was " + status);
            }
        }

        assertThat(mismatches).as("%s access", role).isEmpty();
    }

    @Test
    void requiresPermissionAnnotationAllowsUsersWithThePermission() throws Exception {
        mvc.perform(get("/api/v1/test/permission-probe/annotated/user-manage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + loginAs("SYSTEM_ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void requiresPermissionAnnotationReturns403ProblemOtherwise() throws Exception {
        mvc.perform(get("/api/v1/test/permission-probe/annotated/user-manage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + loginAs("MAINTENANCE_MANAGER")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void userWithSeveralRolesGetsTheUnionOfTheirPermissions() throws Exception {
        UserAccount user = testUsers.create("MAINTENANCE_TECHNICIAN", "INVENTORY_MANAGER");
        String body = login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse().getContentAsString();

        Set<Permission> expected = EnumSet.copyOf(MATRIX.get("MAINTENANCE_TECHNICIAN"));
        expected.addAll(MATRIX.get("INVENTORY_MANAGER"));
        List<String> permissions = JsonPath.read(body, "$.user.permissions");
        assertThat(permissions).containsExactlyInAnyOrderElementsOf(
                expected.stream().map(Permission::name).toList());
    }

    @Test
    void userWithoutRolesCanDoNothing() throws Exception {
        UserAccount user = testUsers.create();
        String body = login(mvc, user.getEmail(), PASSWORD).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.accessToken");

        mvc.perform(get("/api/v1/test/permission-probe/" + Permission.EQUIPMENT_READ.name())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    static List<String> roles() {
        return List.copyOf(MATRIX.keySet());
    }

    private String loginAs(String role) throws Exception {
        UserAccount user = testUsers.create(role);
        String body = login(mvc, user.getEmail(), PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private static List<String> lines() {
        try {
            return new ClassPathResource("access-matrix.csv").getContentAsString(StandardCharsets.UTF_8)
                    .lines().filter(line -> !line.isBlank()).toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Permission> readPermissionRows() {
        return lines().stream().skip(1).map(line -> Permission.valueOf(line.split(",", -1)[0])).toList();
    }

    /** role -> permissions marked with "x" in its column. */
    private static Map<String, Set<Permission>> readMatrix() {
        List<String> lines = lines();
        String[] roles = lines.getFirst().split(",", -1);
        Map<String, Set<Permission>> matrix = new LinkedHashMap<>();
        for (int column = 1; column < roles.length; column++) {
            matrix.put(roles[column], EnumSet.noneOf(Permission.class));
        }
        for (String line : lines.subList(1, lines.size())) {
            String[] cells = line.split(",", -1);
            Permission permission = Permission.valueOf(cells[0]);
            for (int column = 1; column < roles.length; column++) {
                if ("x".equalsIgnoreCase(cells[column].trim())) {
                    matrix.get(roles[column]).add(permission);
                }
            }
        }
        return matrix.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                (a, b) -> a, LinkedHashMap::new));
    }
}
