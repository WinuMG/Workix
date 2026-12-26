package com.workix.inventory;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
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

import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Spare parts and stock movements from start to finish (US-09.1): register parts, receive stock at changing prices,
 * adjust it, list what is low on stock, and the database refusing negative stock.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class SparePartsIT {

    static final String PATH = "/api/v1/parts";

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UserAccount storekeeperAccount;
    String storekeeper;
    String technician;
    String supervisor;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        storekeeperAccount = testUsers.create(organization, "INVENTORY_MANAGER");
        storekeeper = logIn(storekeeperAccount);
        technician = logIn(testUsers.create(organization, "MAINTENANCE_TECHNICIAN"));
        supervisor = logIn(testUsers.create(organization, "PRODUCTION_SUPERVISOR"));
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    ResultActions create(String partNumber, String minimumStock, String opening, String unitCost, String extra)
            throws Exception {
        return call(storekeeper, post(PATH), """
                {"partNumber":"%s","name":"Part %s","unit":"ea","minimumStock":%s,"openingQuantity":%s,\
                "openingUnitCost":%s%s}""".formatted(partNumber, partNumber, minimumStock, opening, unitCost,
                extra.isEmpty() ? "" : "," + extra));
    }

    String part(String partNumber, String minimumStock, String opening, String unitCost) throws Exception {
        return id(create(partNumber, minimumStock, opening, unitCost, "").andExpect(status().isCreated()));
    }

    long version(String id) throws Exception {
        return ((Number) JsonPath.read(call(storekeeper, get(PATH + "/" + id), null).andReturn().getResponse()
                .getContentAsString(), "$.version")).longValue();
    }

    ResultActions adjust(String id, String change, String reason, String notes) throws Exception {
        return call(storekeeper, post(PATH + "/" + id + "/adjustments"),
                "{\"change\":%s,\"reason\":\"%s\",\"notes\":%s}".formatted(change, reason,
                        notes == null ? "null" : "\"" + notes + "\""));
    }

    @Test
    void receiptsKeepAMovingAverageCost() throws Exception {
        String id = id(create("brg-6204", "5", "10", "5.00", "\"category\":\"Bearings\",\"storageLocation\":\"A-01\"")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.partNumber").value("BRG-6204"))
                .andExpect(jsonPath("$.unit").value("EA"))
                .andExpect(jsonPath("$.quantityOnHand").value(10))
                .andExpect(jsonPath("$.averageUnitCost").value(5))
                .andExpect(jsonPath("$.lowStock").value(false)));

        call(storekeeper, post(PATH + "/" + id + "/receipts"), """
                {"quantity":30,"unitCost":7.00,"reference":"GRN-1001"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityOnHand").value(40))
                .andExpect(jsonPath("$.averageUnitCost").value(6.5))
                .andExpect(jsonPath("$.stockValue").value(260));

        call(storekeeper, get(PATH + "/" + id + "/movements"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].type").value("RECEIPT"))
                .andExpect(jsonPath("$.content[0].quantity").value(30))
                .andExpect(jsonPath("$.content[0].value").value(210))
                .andExpect(jsonPath("$.content[0].quantityAfter").value(40))
                .andExpect(jsonPath("$.content[0].averageCostAfter").value(6.5))
                .andExpect(jsonPath("$.content[0].reference").value("GRN-1001"))
                .andExpect(jsonPath("$.content[0].performedBy.id").value(storekeeperAccount.getId().toString()))
                .andExpect(jsonPath("$.content[1].notes").value("Opening balance"));
    }

    @Test
    void adjustmentsCorrectTheStockButNeverBelowZero() throws Exception {
        String id = part("FLT-10", "0", "10", "3.00");

        adjust(id, "-4", "COUNT_CORRECTION", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityOnHand").value(6))
                .andExpect(jsonPath("$.averageUnitCost").value(3));
        adjust(id, "-7", "LOST", null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("STOCK_INSUFFICIENT"))
                .andExpect(jsonPath("$.detail").value("Not enough FLT-10 in stock to remove 7 EA: 6 EA available."));
        adjust(id, "1", "OTHER", " ")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ADJUSTMENT_NOTE_REQUIRED"));
        adjust(id, "0", "FOUND", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        call(storekeeper, get(PATH + "/" + id + "/movements"), null)
                .andExpect(jsonPath("$.content[0].type").value("ADJUSTMENT"))
                .andExpect(jsonPath("$.content[0].quantity").value(-4))
                .andExpect(jsonPath("$.content[0].adjustmentReason").value("COUNT_CORRECTION"));
    }

    @Test
    void movementsNobodyMadeAreListedWithoutAPerson() throws Exception {
        String id = id(call(storekeeper, post(PATH), """
                {"partNumber":"SYS-1","name":"Opening stock","unit":"EA","openingQuantity":4,"openingUnitCost":2.5}""")
                .andExpect(status().isCreated()));
        // As the demo stock is recorded: by the system.
        jdbc.update("UPDATE stock_movement SET performed_by = NULL WHERE part_id = ?", UUID.fromString(id));

        call(storekeeper, get(PATH + "/" + id + "/movements"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].quantity").value(4))
                .andExpect(jsonPath("$.content[0].performedBy").isEmpty());
    }

    @Test
    void theDatabaseRejectsNegativeStockAndOverReservation() throws Exception {
        String id = part("SEAL-1", "0", "2", "1.00");

        assertThatThrownBy(() -> jdbc.update("update spare_part set quantity_on_hand = -1 where id = ?::uuid", id))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_spare_part_on_hand");
        assertThatThrownBy(() -> jdbc.update("update spare_part set quantity_reserved = 3 where id = ?::uuid", id))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_spare_part_reserved");
    }

    @Test
    void lowStockListsActivePartsAtOrBelowTheirMinimum() throws Exception {
        String low = part("LOW-1", "5", "2", "10.00");
        String out = part("OUT-1", "0", "0", "0");
        part("OK-1", "1", "10", "1.50");
        id(create("OLD-1", "3", "0", "0", "\"active\":false").andExpect(status().isCreated()));

        call(storekeeper, get(PATH + "?lowStock=true"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", containsInAnyOrder(low, out)))
                .andExpect(jsonPath("$.content[?(@.id == '%s')].lowStock".formatted(low)).value(true));
        call(storekeeper, get(PATH + "/summary"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeParts").value(3))
                .andExpect(jsonPath("$.lowStock").value(2))
                .andExpect(jsonPath("$.outOfStock").value(1))
                .andExpect(jsonPath("$.stockValue").value(35));
        call(technician, get(PATH + "?q=ok-"), null)
                .andExpect(jsonPath("$.totalElements").value(1));
        call(technician, get(PATH + "?active=false"), null)
                .andExpect(jsonPath("$.content[0].partNumber").value("OLD-1"));
    }

    @Test
    void partNumbersAreUniqueAndStockMovesDoNotMakeEditsStale() throws Exception {
        String id = part("brg-1", "0", "5", "2.00");
        create("BRG-1", "0", "0", "0", "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PART_NUMBER_TAKEN"));

        long readVersion = version(id);
        call(storekeeper, post(PATH + "/" + id + "/receipts"), "{\"quantity\":1,\"unitCost\":2}")
                .andExpect(status().isOk());
        String edit = """
                {"partNumber":"BRG-1","name":"Ball bearing","unit":"EA","minimumStock":2,"active":true,"version":%d}""";
        call(storekeeper, put(PATH + "/" + id), edit.formatted(readVersion))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Ball bearing"))
                .andExpect(jsonPath("$.quantityOnHand").value(6));
        call(storekeeper, put(PATH + "/" + id), edit.formatted(readVersion))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void deactivatedPartsReceiveNothing() throws Exception {
        String id = id(create("OLD-2", "0", "0", "0", "\"active\":false").andExpect(status().isCreated()));
        call(storekeeper, post(PATH + "/" + id + "/receipts"), "{\"quantity\":1,\"unitCost\":2}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PART_INACTIVE"));
    }

    @Test
    void whoMayDoWhat() throws Exception {
        String id = part("BLT-1", "0", "1", "1");
        call(technician, get(PATH + "/" + id), null).andExpect(status().isOk());
        call(technician, post(PATH + "/" + id + "/receipts"), "{\"quantity\":1,\"unitCost\":2}")
                .andExpect(status().isForbidden());
        call(supervisor, get(PATH), null).andExpect(status().isForbidden());
        call(storekeeper, get(PATH + "/" + UUID.randomUUID() + "/movements"), null)
                .andExpect(status().isNotFound());
    }
}
