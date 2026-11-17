package com.workix.organization;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.organization.OrganizationTestSupport.Registered;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static com.workix.organization.OrganizationTestSupport.registerAndLogIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Departments and the location hierarchy (US-03.2, sub-task 03.2.1). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class OrganizationStructureIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    Registered organization;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = registerAndLogIn(mvc);
    }

    ResultActions call(MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, organization.token(), request, body);
    }

    @Nested
    class Departments {

        @Test
        void createsEditsAndDeactivatesADepartment() throws Exception {
            String id = id(call(post("/api/v1/departments"), """
                    {"name":" Press shop ","code":"ps-1","description":"Stamping","downtimeCostPerHour":1500.5}""")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.name").value("Press shop"))
                    .andExpect(jsonPath("$.code").value("PS-1"))
                    .andExpect(jsonPath("$.downtimeCostPerHour").value(1500.5))
                    .andExpect(jsonPath("$.active").value(true)));

            call(put("/api/v1/departments/" + id), """
                    {"name":"Press shop","code":"","downtimeCostPerHour":null,"version":0}""")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").doesNotExist())
                    .andExpect(jsonPath("$.downtimeCostPerHour").doesNotExist());

            call(post("/api/v1/departments/" + id + "/deactivate"), null)
                    .andExpect(jsonPath("$.active").value(false));
            call(get("/api/v1/departments").param("active", "true"), null)
                    .andExpect(jsonPath("$.totalElements").value(0));
            call(post("/api/v1/departments/" + id + "/activate"), null)
                    .andExpect(jsonPath("$.active").value(true));
        }

        @Test
        void namesAndCodesAreUniqueInTheOrganization() throws Exception {
            call(post("/api/v1/departments"), "{\"name\":\"Assembly\",\"code\":\"ASM\"}")
                    .andExpect(status().isCreated());

            call(post("/api/v1/departments"), "{\"name\":\"ASSEMBLY\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DEPARTMENT_NAME_TAKEN"));
            call(post("/api/v1/departments"), "{\"name\":\"Final assembly\",\"code\":\"asm\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DEPARTMENT_CODE_TAKEN"));

            // Another organization may use the same name and code.
            Registered other = registerAndLogIn(mvc);
            OrganizationTestSupport.as(mvc, other.token(), post("/api/v1/departments"),
                            "{\"name\":\"Assembly\",\"code\":\"ASM\"}")
                    .andExpect(status().isCreated());
        }

        @Test
        void validatesTheInput() throws Exception {
            call(post("/api/v1/departments"), """
                    {"name":"","code":"has spaces","downtimeCostPerHour":-5}""")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.hasItems(
                            "name", "code", "downtimeCostPerHour")));
        }

        @Test
        void searchesByNameOrCode() throws Exception {
            call(post("/api/v1/departments"), "{\"name\":\"Utilities\",\"code\":\"UTL\"}");
            call(post("/api/v1/departments"), "{\"name\":\"Paint shop\",\"code\":\"PNT\"}");

            call(get("/api/v1/departments").param("q", "pnt"), null)
                    .andExpect(jsonPath("$.content[*].name", contains("Paint shop")));
            call(get("/api/v1/departments"), null)
                    .andExpect(jsonPath("$.content[*].name", contains("Paint shop", "Utilities")));
        }
    }

    @Nested
    class Locations {

        @Test
        void buildsTheSiteAreaLineHierarchy() throws Exception {
            String site = create("SITE", null, "Main plant");
            String area = create("AREA", site, "Packaging");
            String line = id(call(post("/api/v1/locations"), body("PRODUCTION_LINE", area, "Line 2"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.parentId").value(area))
                    .andExpect(jsonPath("$.path").value("Main plant / Packaging / Line 2")));
            create("AREA", site, "Assembly");

            call(get("/api/v1/locations/tree"), null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].name").value("Main plant"))
                    .andExpect(jsonPath("$[0].children[*].name", contains("Assembly", "Packaging")))
                    .andExpect(jsonPath("$[0].children[1].children[0].id").value(line));
            call(get("/api/v1/locations").param("type", "AREA").param("parentId", site), null)
                    .andExpect(jsonPath("$.totalElements").value(2));
        }

        @Test
        void eachLevelMustSitInTheRightParent() throws Exception {
            String site = create("SITE", null, "Plant");
            String area = create("AREA", site, "Hall");

            expectInvalidParent(body("SITE", site, "Nested site"));
            expectInvalidParent(body("AREA", null, "Orphan area"));
            expectInvalidParent(body("AREA", area, "Area in area"));
            expectInvalidParent(body("PRODUCTION_LINE", site, "Line in site"));
            expectInvalidParent(body("AREA", "0195f3a0-0000-7000-8000-0000000000ff", "Unknown parent"));
        }

        @Test
        void namesAreUniqueAmongSiblings() throws Exception {
            String first = create("SITE", null, "North");
            String second = create("SITE", null, "South");
            create("AREA", first, "Stores");

            call(post("/api/v1/locations"), body("SITE", null, "north"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("LOCATION_NAME_TAKEN"));
            call(post("/api/v1/locations"), body("AREA", first, "STORES"))
                    .andExpect(status().isConflict());
            call(post("/api/v1/locations"), body("AREA", second, "Stores"))
                    .andExpect(status().isCreated());
        }

        @Test
        void locationsAreDeactivatedFromTheBottomUp() throws Exception {
            String site = create("SITE", null, "Old plant");
            String area = create("AREA", site, "Old hall");

            call(post("/api/v1/locations/" + site + "/deactivate"), null)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("LOCATION_HAS_ACTIVE_CHILDREN"));

            call(post("/api/v1/locations/" + area + "/deactivate"), null).andExpect(status().isOk());
            call(post("/api/v1/locations/" + site + "/deactivate"), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

            call(post("/api/v1/locations"), body("AREA", site, "New hall"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("LOCATION_PARENT_INACTIVE"));
            call(post("/api/v1/locations/" + area + "/activate"), null)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("LOCATION_PARENT_INACTIVE"));
            call(post("/api/v1/locations/" + site + "/activate"), null).andExpect(status().isOk());
            call(post("/api/v1/locations/" + area + "/activate"), null).andExpect(status().isOk());
        }

        @Test
        void renamesKeepTheParentAndCheckTheVersion() throws Exception {
            String site = create("SITE", null, "Plant A");
            String area = create("AREA", site, "Hall 1");

            call(put("/api/v1/locations/" + area), "{\"name\":\"Hall One\",\"version\":0}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.path").value("Plant A / Hall One"));
            call(put("/api/v1/locations/" + area), "{\"name\":\"Hall Uno\",\"version\":0}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        }

        @Test
        void anotherOrganizationsTreeDoesNotShowThem() throws Exception {
            String site = create("SITE", null, "Secret plant");
            create("AREA", site, "Secret hall");

            Registered other = registerAndLogIn(mvc);
            String tree = OrganizationTestSupport.as(mvc, other.token(), get("/api/v1/locations/tree"), null)
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

            assertThat(JsonPath.<List<?>>read(tree, "$")).isEmpty();
            assertThat(tree).doesNotContain("Secret");
        }

        private String create(String type, String parentId, String name) throws Exception {
            return id(call(post("/api/v1/locations"), body(type, parentId, name)).andExpect(status().isCreated()));
        }

        private void expectInvalidParent(String body) throws Exception {
            call(post("/api/v1/locations"), body)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVALID_LOCATION_PARENT"));
        }

        private static String body(String type, String parentId, String name) {
            return parentId == null
                    ? "{\"type\":\"%s\",\"name\":\"%s\"}".formatted(type, name)
                    : "{\"type\":\"%s\",\"parentId\":\"%s\",\"name\":\"%s\"}".formatted(type, parentId, name);
        }
    }
}
