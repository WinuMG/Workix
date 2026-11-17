package com.workix.equipment;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.organization.OrganizationTestSupport;
import com.workix.organization.OrganizationTestSupport.Registered;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static com.workix.organization.OrganizationTestSupport.registerAndLogIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The equipment registry (US-04.1, sub-tasks 04.1.1 and 04.1.2). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
@RecordApplicationEvents
class EquipmentRegistryIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    ApplicationEvents events;

    Registered organization;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = registerAndLogIn(mvc);
    }

    ResultActions call(MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, organization.token(), request, body);
    }

    String department(String name, String downtimeCostPerHour) throws Exception {
        return id(call(post("/api/v1/departments"),
                "{\"name\":\"%s\",\"downtimeCostPerHour\":%s}".formatted(name, downtimeCostPerHour))
                .andExpect(status().isCreated()));
    }

    String location(String type, String parentId, String name) throws Exception {
        String parent = parentId == null ? "null" : "\"" + parentId + "\"";
        return id(call(post("/api/v1/locations"),
                "{\"type\":\"%s\",\"parentId\":%s,\"name\":\"%s\"}".formatted(type, parent, name))
                .andExpect(status().isCreated()));
    }

    String category(String name) throws Exception {
        return id(call(post("/api/v1/equipment-categories"), "{\"name\":\"%s\"}".formatted(name))
                .andExpect(status().isCreated()));
    }

    /** The smallest valid body plus {@code extra} JSON members, for example {@code "\"departmentId\":\"...\""}. */
    static String body(String assetCode, String name, String extra) {
        return body(assetCode, name, "MEDIUM", extra);
    }

    static String body(String assetCode, String name, String criticality, String extra) {
        return "{\"assetCode\":\"%s\",\"name\":\"%s\",\"criticality\":\"%s\"%s}"
                .formatted(assetCode, name, criticality, extra.isEmpty() ? "" : "," + extra);
    }

    String equipment(String assetCode, String name, String extra) throws Exception {
        return id(call(post("/api/v1/equipment"), body(assetCode, name, extra)).andExpect(status().isCreated()));
    }

    @Nested
    class Registering {

        @Test
        void registersEquipmentWithEverythingTheSpecificationLists() throws Exception {
            String press = category("Hydraulic press");
            String production = department("Production", "null");
            String site = location("SITE", null, "Main plant");
            String area = location("AREA", site, "Press shop");
            String line = location("PRODUCTION_LINE", area, "Press line 1");

            String id = id(call(post("/api/v1/equipment"), """
                    {"assetCode":" prs-01 ","name":" 200 t press ","description":"Main stamping press",\
                    "categoryId":"%s","manufacturer":"Schuler","modelNumber":"HPX-200","serialNumber":"SN-1",\
                    "departmentId":"%s","locationId":"%s","purchaseDate":"2021-02-01","installationDate":"2021-03-01",\
                    "warrantyExpiry":"2024-03-01","criticality":"CRITICAL","downtimeCostPerHour":4200.50,\
                    "initialMeterReading":18250.5}""".formatted(press, production, line))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.assetCode").value("PRS-01"))
                    .andExpect(jsonPath("$.name").value("200 t press"))
                    .andExpect(jsonPath("$.status").value("RUNNING"))
                    .andExpect(jsonPath("$.category.name").value("Hydraulic press"))
                    .andExpect(jsonPath("$.department.name").value("Production"))
                    .andExpect(jsonPath("$.location.path").value("Main plant / Press shop / Press line 1"))
                    .andExpect(jsonPath("$.location.type").value("PRODUCTION_LINE"))
                    .andExpect(jsonPath("$.installationDate").value("2021-03-01"))
                    .andExpect(jsonPath("$.criticality").value("CRITICAL"))
                    .andExpect(jsonPath("$.currentMeterReading").value(18250.5))
                    .andExpect(jsonPath("$.effectiveDowntimeCostPerHour.perHour").value(4200.5))
                    .andExpect(jsonPath("$.effectiveDowntimeCostPerHour.source").value("EQUIPMENT"))
                    .andExpect(jsonPath("$.version").value(0)));

            call(get("/api/v1/equipment/" + id), null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.serialNumber").value("SN-1"))
                    .andExpect(jsonPath("$.retiredAt").doesNotExist());
        }

        @Test
        void downtimeCostComesFromTheEquipmentThenTheDepartmentThenTheOrganization() throws Exception {
            String settings = call(get("/api/v1/settings"), null).andReturn().getResponse().getContentAsString();
            call(put("/api/v1/settings"), JsonPath.parse(settings)
                    .set("$.settings.defaultDowntimeCostPerHour", 900)
                    .delete("$.updatedAt")
                    .jsonString())
                    .andExpect(status().isOk());

            String withRate = department("Assembly", "1500.00");
            String withoutRate = department("Stores", "null");

            String own = equipment("A-1", "Own rate", "\"departmentId\":\"%s\",\"downtimeCostPerHour\":2000"
                    .formatted(withRate));
            String fromDepartment = equipment("A-2", "Department rate", "\"departmentId\":\"" + withRate + "\"");
            String fromDefault = equipment("A-3", "Default rate", "\"departmentId\":\"" + withoutRate + "\"");
            String noDepartment = equipment("A-4", "No department", "");

            expectCost(own, 2000, "EQUIPMENT");
            expectCost(fromDepartment, 1500, "DEPARTMENT");
            expectCost(fromDefault, 900, "ORGANIZATION");
            expectCost(noDepartment, 900, "ORGANIZATION");

            call(get("/api/v1/equipment").param("sort", "assetCode"), null)
                    .andExpect(jsonPath("$.content[*].effectiveDowntimeCostPerHour.source")
                            .value(org.hamcrest.Matchers.contains("EQUIPMENT", "DEPARTMENT", "ORGANIZATION",
                                    "ORGANIZATION")));
        }

        private void expectCost(String id, int perHour, String source) throws Exception {
            call(get("/api/v1/equipment/" + id), null)
                    .andExpect(jsonPath("$.effectiveDowntimeCostPerHour.perHour").value(perHour))
                    .andExpect(jsonPath("$.effectiveDowntimeCostPerHour.source").value(source));
        }

        @Test
        void assetCodesAreUniqueWithinEachOrganization() throws Exception {
            equipment("CNV-01", "Conveyor", "");

            call(post("/api/v1/equipment"), body("cnv-01", "Another conveyor", ""))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ASSET_CODE_TAKEN"));

            String other = equipment("CNV-02", "Second conveyor", "");
            call(put("/api/v1/equipment/" + other), body("CNV-01", "Second conveyor", "\"version\":0"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ASSET_CODE_TAKEN"));

            Registered elsewhere = registerAndLogIn(mvc);
            OrganizationTestSupport.as(mvc, elsewhere.token(), post("/api/v1/equipment"),
                            body("CNV-01", "Their conveyor", ""))
                    .andExpect(status().isCreated());
        }

        @Test
        void validatesTheInput() throws Exception {
            call(post("/api/v1/equipment"), """
                    {"assetCode":"-x","name":" ","downtimeCostPerHour":-1,"initialMeterReading":-5}""")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder(
                            "assetCode", "name", "criticality", "downtimeCostPerHour", "initialMeterReading")));

            call(post("/api/v1/equipment"), body("P-1", "Pump",
                    "\"purchaseDate\":\"2024-05-01\",\"installationDate\":\"2024-04-30\""))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INSTALLED_BEFORE_PURCHASE"));
        }
    }

    @Nested
    class References {

        @Test
        void categoriesDepartmentsAndLocationsMustBelongToTheOrganization() throws Exception {
            Registered elsewhere = registerAndLogIn(mvc);
            String theirDepartment = id(OrganizationTestSupport.as(mvc, elsewhere.token(), post("/api/v1/departments"),
                    "{\"name\":\"Theirs\"}").andExpect(status().isCreated()));

            expectRejected("\"categoryId\":\"" + UUID.randomUUID() + "\"", "UNKNOWN_CATEGORY");
            expectRejected("\"departmentId\":\"" + theirDepartment + "\"", "UNKNOWN_DEPARTMENT");
            expectRejected("\"locationId\":\"" + UUID.randomUUID() + "\"", "UNKNOWN_LOCATION");
        }

        @Test
        void newAssignmentsMustBeActiveButExistingOnesMayStay() throws Exception {
            String department = department("Paint shop", "null");
            String site = location("SITE", null, "Old plant");
            String id = equipment("PNT-01", "Paint robot",
                    "\"departmentId\":\"%s\",\"locationId\":\"%s\"".formatted(department, site));

            call(post("/api/v1/departments/" + department + "/deactivate"), null).andExpect(status().isOk());
            call(post("/api/v1/locations/" + site + "/deactivate"), null).andExpect(status().isOk());

            expectRejected("\"departmentId\":\"" + department + "\"", "DEPARTMENT_INACTIVE");
            expectRejected("\"locationId\":\"" + site + "\"", "LOCATION_INACTIVE");
            call(put("/api/v1/equipment/" + id), body("PNT-01", "Paint robot 2",
                    "\"departmentId\":\"%s\",\"locationId\":\"%s\",\"version\":0".formatted(department, site)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Paint robot 2"))
                    .andExpect(jsonPath("$.department.active").value(false))
                    .andExpect(jsonPath("$.location.active").value(false));
        }

        private void expectRejected(String extra, String code) throws Exception {
            call(post("/api/v1/equipment"), body("R-" + UUID.randomUUID().toString().substring(0, 8), "Machine", extra))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value(code));
        }
    }

    @Nested
    class Lifecycle {

        @Test
        void conflictingEditsAreRejected() throws Exception {
            String id = equipment("LTH-01", "Lathe", "");

            call(put("/api/v1/equipment/" + id), body("LTH-01", "Lathe A", "\"version\":0"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(1));
            call(put("/api/v1/equipment/" + id), body("LTH-01", "Lathe B", "\"version\":0"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        }

        @Test
        void retiredEquipmentKeepsItsRecordAndIsReadOnly() throws Exception {
            String id = equipment("DRL-01", "Drill", "");

            call(post("/api/v1/equipment/" + id + "/retire"), "{\"version\":0}")
                    .andExpect(status().isBadRequest());
            call(post("/api/v1/equipment/" + id + "/retire"), "{\"reason\":\"Replaced by DRL-02\",\"version\":0}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("RETIRED"))
                    .andExpect(jsonPath("$.retiredAt").value(T0.toString()))
                    .andExpect(jsonPath("$.retirementReason").value("Replaced by DRL-02"));

            assertThat(events.stream(EquipmentStatusChanged.class)).singleElement().satisfies(event -> {
                assertThat(event.equipmentId()).hasToString(id);
                assertThat(event.organizationId()).isEqualTo(organization.organizationId());
                assertThat(event.previousStatus()).isEqualTo(EquipmentStatus.RUNNING);
                assertThat(event.newStatus()).isEqualTo(EquipmentStatus.RETIRED);
                assertThat(event.changedBy()).isEqualTo(organization.administratorId());
                assertThat(event.reason()).isEqualTo("Replaced by DRL-02");
            });

            call(put("/api/v1/equipment/" + id), body("DRL-01", "Drill", "\"version\":1"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("EQUIPMENT_RETIRED"));
            call(post("/api/v1/equipment/" + id + "/retire"), "{\"reason\":\"Again\",\"version\":1}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
            call(get("/api/v1/equipment/" + id), null).andExpect(status().isOk());
        }

        @Test
        void readOnlyRolesCanLookButNotChange() throws Exception {
            String id = equipment("MIX-01", "Mixer", "");
            String token = loggedInTechnician();

            OrganizationTestSupport.as(mvc, token, get("/api/v1/equipment/" + id), null)
                    .andExpect(status().isOk());
            OrganizationTestSupport.as(mvc, token, get("/api/v1/equipment"), null)
                    .andExpect(status().isOk());
            OrganizationTestSupport.as(mvc, token, post("/api/v1/equipment"), body("MIX-02", "Mixer", ""))
                    .andExpect(status().isForbidden());
            OrganizationTestSupport.as(mvc, token, post("/api/v1/equipment/" + id + "/retire"),
                            "{\"reason\":\"No\",\"version\":0}")
                    .andExpect(status().isForbidden());
            OrganizationTestSupport.as(mvc, token, post("/api/v1/equipment-categories"), "{\"name\":\"Mixers\"}")
                    .andExpect(status().isForbidden());
        }

        private String loggedInTechnician() throws Exception {
            String roles = call(get("/api/v1/roles"), null).andReturn().getResponse().getContentAsString();
            List<String> technician = JsonPath.read(roles,
                    "$.content[?(@.code == 'MAINTENANCE_TECHNICIAN')].id");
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

    @Nested
    class Searching {

        String presses;
        String plant;

        @BeforeEach
        void setUpEquipment() throws Exception {
            presses = category("Presses");
            String production = department("Production", "null");
            plant = location("SITE", null, "Plant");
            String area = location("AREA", plant, "Press shop");
            String line = location("PRODUCTION_LINE", area, "Line 1");
            String other = location("SITE", null, "Warehouse");

            call(post("/api/v1/equipment"), body("PRS-01", "Big press", "CRITICAL",
                    "\"categoryId\":\"%s\",\"locationId\":\"%s\",\"serialNumber\":\"XK-9\",\"departmentId\":\"%s\""
                            .formatted(presses, line, production)))
                    .andExpect(status().isCreated());
            EquipmentRegistryIT.this.equipment("PRS-02", "Small press",
                    "\"categoryId\":\"%s\",\"locationId\":\"%s\"".formatted(presses, area));
            EquipmentRegistryIT.this.equipment("FRK-01", "Forklift", "\"locationId\":\"" + other + "\"");
            String retired = EquipmentRegistryIT.this.equipment("FRK-00", "Old forklift", "");
            call(post("/api/v1/equipment/" + retired + "/retire"), "{\"reason\":\"Scrapped\",\"version\":0}")
                    .andExpect(status().isOk());
        }

        private String idOf(String assetCode) throws Exception {
            String list = call(get("/api/v1/equipment").param("q", assetCode), null)
                    .andReturn().getResponse().getContentAsString();
            return JsonPath.read(list, "$.content[0].id");
        }

        private ResultActions search(String... params) throws Exception {
            MockHttpServletRequestBuilder request = get("/api/v1/equipment").param("sort", "assetCode");
            for (int i = 0; i < params.length; i += 2) {
                request.param(params[i], params[i + 1]);
            }
            return call(request, null).andExpect(status().isOk());
        }

        private void expectCodes(ResultActions result, String... codes) throws Exception {
            if (codes.length == 0) {
                result.andExpect(jsonPath("$.content").isEmpty());
            } else {
                result.andExpect(jsonPath("$.content[*].assetCode").value(org.hamcrest.Matchers.contains(codes)));
            }
        }

        @Test
        void searchesNameAssetCodeAndSerialNumber() throws Exception {
            expectCodes(search("q", "press"), "PRS-01", "PRS-02");
            expectCodes(search("q", "xk-9"), "PRS-01");
            expectCodes(search("q", "frk"), "FRK-00", "FRK-01");
            expectCodes(search("q", "%"));
        }

        @Test
        void filtersByStatusCriticalityCategoryAndDepartment() throws Exception {
            expectCodes(search("status", "RUNNING"), "FRK-01", "PRS-01", "PRS-02");
            expectCodes(search("status", "RETIRED"), "FRK-00");
            expectCodes(search("criticality", "CRITICAL", "criticality", "LOW"), "PRS-01");
            expectCodes(search("categoryId", presses), "PRS-01", "PRS-02");
            expectCodes(search("departmentId", JsonPath.read(
                    call(get("/api/v1/equipment/" + idOf("PRS-01")), null).andReturn().getResponse()
                            .getContentAsString(), "$.department.id")), "PRS-01");
        }

        @Test
        void aLocationAlsoFindsTheEquipmentInsideIt() throws Exception {
            expectCodes(search("locationId", plant), "PRS-01", "PRS-02");
            expectCodes(search("locationId", UUID.randomUUID().toString()));
        }

        @Test
        void sortsByCriticalityInItsNaturalOrder() throws Exception {
            call(get("/api/v1/equipment").param("sort", "criticality,desc").param("sort", "assetCode")
                            .param("status", "RUNNING"), null)
                    .andExpect(jsonPath("$.content[*].assetCode")
                            .value(org.hamcrest.Matchers.contains("PRS-01", "FRK-01", "PRS-02")));
        }

        @Test
        void countsEquipmentByStatus() throws Exception {
            call(get("/api/v1/equipment/summary"), null)
                    .andExpect(jsonPath("$.total").value(4))
                    .andExpect(jsonPath("$.byStatus.RUNNING").value(3))
                    .andExpect(jsonPath("$.byStatus.STOPPED").value(0))
                    .andExpect(jsonPath("$.byStatus.RETIRED").value(1))
                    .andExpect(jsonPath("$.criticalInService").value(1));
        }
    }

    @Nested
    class Categories {

        @Test
        void addsAndListsCategories() throws Exception {
            category("Pumps");
            call(post("/api/v1/equipment-categories"), "{\"name\":\" PUMPS \"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"));
            call(get("/api/v1/equipment-categories"), null)
                    .andExpect(jsonPath("$.content[*].name").value(hasItem("Pumps")))
                    .andExpect(jsonPath("$.totalElements").value(1));
        }
    }
}
