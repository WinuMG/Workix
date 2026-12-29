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

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Suppliers (US-09.3) and purchase requests (US-09.4) from start to finish: what is low is suggested, requested,
 * approved by someone else, ordered, received in two deliveries into stock and closed; who may do what; and that a
 * delivery is never booked twice.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class PurchasingIT {

    static final String REQUESTS = "/api/v1/purchase-requests";
    static final String SUPPLIERS = "/api/v1/suppliers";
    static final String PARTS = "/api/v1/parts";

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
    String factoryManager;
    String maintenanceManager;
    String technician;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        storekeeperAccount = testUsers.create(organization, "INVENTORY_MANAGER");
        storekeeper = logIn(storekeeperAccount);
        factoryManager = logIn(testUsers.create(organization, "FACTORY_MANAGER"));
        maintenanceManager = logIn(testUsers.create(organization, "MAINTENANCE_MANAGER"));
        technician = logIn(testUsers.create(organization, "MAINTENANCE_TECHNICIAN"));
    }

    String logIn(UserAccount user) throws Exception {
        return JsonPath.read(body(IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk())), "$.accessToken");
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String supplier(String name) throws Exception {
        return id(call(storekeeper, post(SUPPLIERS), "{\"name\":\"%s\"}".formatted(name))
                .andExpect(status().isCreated()));
    }

    String part(String number, String minimum, String maximum, String onHand, String cost) throws Exception {
        return id(call(storekeeper, post(PARTS), """
                {"partNumber":"%s","name":"Part %s","unit":"EA","minimumStock":%s,"maximumStock":%s,\
                "openingQuantity":%s,"openingUnitCost":%s}""".formatted(number, number, minimum, maximum, onHand, cost))
                .andExpect(status().isCreated()));
    }

    static String line(String part, String quantity) {
        return "{\"partId\":\"%s\",\"quantity\":%s}".formatted(part, quantity);
    }

    ResultActions draft(String token, String supplier, String... lines) throws Exception {
        return call(token, post(REQUESTS), "{\"supplierId\":%s,\"reason\":\"Running low\",\"lines\":[%s]}".formatted(
                supplier == null ? "null" : "\"" + supplier + "\"", String.join(",", lines)));
    }

    String read(String id) throws Exception {
        return body(call(storekeeper, get(REQUESTS + "/" + id), null).andExpect(status().isOk()));
    }

    /** Takes the step on the request's current version. */
    ResultActions step(String token, String id, String action, String fields) throws Exception {
        return call(token, post(REQUESTS + "/" + id + "/" + action), "{\"version\":%s%s}".formatted(
                JsonPath.read(read(id), "$.version").toString(), fields));
    }

    String ordered(String supplier, String... lines) throws Exception {
        String id = id(draft(storekeeper, supplier, lines).andExpect(status().isCreated()));
        step(storekeeper, id, "submit", "").andExpect(status().isOk());
        step(factoryManager, id, "approve", "").andExpect(status().isOk());
        step(storekeeper, id, "order", ",\"supplierId\":\"%s\"".formatted(supplier)).andExpect(status().isOk());
        return id;
    }

    String arrival(String request, String part, String quantity, String cost) throws Exception {
        List<String> line = JsonPath.read(read(request), "$.lines[?(@.part.id == '" + part + "')].id");
        return "{\"lineId\":\"%s\",\"quantity\":%s,\"unitCost\":%s}".formatted(line.getFirst(), quantity, cost);
    }

    @Test
    void whatIsLowIsRequestedApprovedOrderedAndReceivedIntoStock() throws Exception {
        String supplier = supplier("Bearings & Co");
        String bearing = part("BRG-1", "5", "20", "4", "5.00");
        String belt = part("BLT-1", "5", "10", "2", "10.00");
        part("FULL-1", "1", "10", "10", "1.00");

        call(maintenanceManager, get(REQUESTS + "/suggestions"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].part.partNumber", containsInAnyOrder("BRG-1", "BLT-1")))
                .andExpect(jsonPath("$[?(@.part.partNumber=='BRG-1')].suggestedQuantity", contains(16.0)));

        String request = id(draft(maintenanceManager, supplier, line(bearing, "16"), line(belt, "8"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.numberLabel").value("PR-000001"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.estimatedTotal").value(160))
                .andExpect(jsonPath("$.lines[0].estimatedUnitCost").value(5))
                .andExpect(jsonPath("$.allowedActions", containsInAnyOrder("EDIT", "SUBMIT", "CANCEL"))));
        step(maintenanceManager, request, "submit", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.allowedActions", contains("CANCEL")));

        call(factoryManager, get(REQUESTS + "/summary"), null).andExpect(jsonPath("$.toDecide").value(1));
        call(storekeeper, get(REQUESTS + "/summary"), null).andExpect(jsonPath("$.submitted").value(1))
                .andExpect(jsonPath("$.toDecide").value(0));
        step(factoryManager, request, "approve", ",\"note\":\"Go ahead\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.decisionNote").value("Go ahead"))
                .andExpect(jsonPath("$.allowedActions", empty()));

        step(storekeeper, request, "order", """
                ,"supplierId":"%s","reference":"PO-77","expectedOn":"2026-11-20\"""".formatted(supplier))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ORDERED"))
                .andExpect(jsonPath("$.allowedActions", containsInAnyOrder("RECEIVE", "CLOSE")));
        call(storekeeper, get(PARTS + "/" + bearing), null).andExpect(jsonPath("$.quantityOnOrder").value(16))
                .andExpect(jsonPath("$.suggestedOrder").value(0));
        call(storekeeper, get(REQUESTS + "/summary"), null).andExpect(jsonPath("$.onOrder").value(1))
                .andExpect(jsonPath("$.onOrderCost").value(160));

        // (4 * 5.00 + 6 * 7.50) / 10 = 6.50
        step(storekeeper, request, "receipts", ",\"reference\":\"DN-1\",\"lines\":[%s]".formatted(
                arrival(request, bearing, "6", "7.50"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_RECEIVED"));
        call(storekeeper, get(PARTS + "/" + bearing), null).andExpect(jsonPath("$.quantityOnHand").value(10))
                .andExpect(jsonPath("$.averageUnitCost").value(6.5))
                .andExpect(jsonPath("$.quantityOnOrder").value(10));
        call(storekeeper, get(PARTS + "/" + bearing + "/movements"), null)
                .andExpect(jsonPath("$.content[0].type").value("RECEIPT"))
                .andExpect(jsonPath("$.content[0].reference").value("DN-1"))
                .andExpect(jsonPath("$.content[0].purchaseRequest.numberLabel").value("PR-000001"))
                .andExpect(jsonPath("$.content[0].performedBy.id").value(storekeeperAccount.getId().toString()));

        step(storekeeper, request, "receipts", ",\"lines\":[%s,%s]".formatted(
                arrival(request, bearing, "10", "6.50"), arrival(request, belt, "8", "10")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RECEIVED"))
                .andExpect(jsonPath("$.lines[*].quantityOutstanding", contains(0.0, 0.0)));
        // Without a delivery note the movement names the request.
        call(storekeeper, get(PARTS + "/" + belt + "/movements"), null)
                .andExpect(jsonPath("$.content[0].reference").value("PR-000001"));
        step(storekeeper, request, "close", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED")).andExpect(jsonPath("$.allowedActions", empty()));
        call(storekeeper, get(REQUESTS + "/suggestions"), null).andExpect(jsonPath("$", empty()));
    }

    @Test
    void nobodyApprovesTheirOwnRequestAndOnlyApproversDecide() throws Exception {
        String both = logIn(testUsers.create(organization, "FACTORY_MANAGER", "INVENTORY_MANAGER"));
        String request = id(draft(both, null, line(part("OWN-1", "1", "5", "0", "1"), "5"))
                .andExpect(status().isCreated()));
        step(both, request, "submit", "").andExpect(status().isOk());

        step(both, request, "approve", "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("OWN_PURCHASE_REQUEST"));
        call(both, get(REQUESTS + "/summary"), null).andExpect(jsonPath("$.toDecide").value(0));
        step(storekeeper, request, "approve", "").andExpect(status().isForbidden());
        step(maintenanceManager, request, "reject", ",\"reason\":\"No\"").andExpect(status().isForbidden());

        step(factoryManager, request, "reject", "").andExpect(status().isBadRequest());
        step(factoryManager, request, "reject", ",\"reason\":\"Too expensive\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.decisionNote").value("Too expensive"));
        step(factoryManager, request, "approve", "").andExpect(status().isConflict());
    }

    @Test
    void draftsBelongToTheirRequesterAndTheStore() throws Exception {
        String part = part("DRF-1", "1", "5", "0", "1");
        String other = part("DRF-2", "1", "5", "0", "1");
        String request = id(draft(storekeeper, null, line(part, "5")).andExpect(status().isCreated()));

        call(technician, post(REQUESTS), "{\"lines\":[%s]}".formatted(line(part, "1")))
                .andExpect(status().isForbidden());
        call(technician, get(REQUESTS + "/" + request), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedActions", empty()));
        step(maintenanceManager, request, "submit", "").andExpect(status().isForbidden());
        step(maintenanceManager, request, "cancel", "").andExpect(status().isForbidden());

        // The store may finish what the maintenance manager started; an old version is refused.
        String theirs = id(draft(maintenanceManager, null, line(part, "5")).andExpect(status().isCreated()));
        String update = "{\"lines\":[%s,%s],\"version\":%s}";
        String version = JsonPath.read(read(theirs), "$.version").toString();
        call(storekeeper, put(REQUESTS + "/" + theirs), update.formatted(line(other, "2"), line(part, "3"), version))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[*].part.partNumber", contains("DRF-2", "DRF-1")))
                .andExpect(jsonPath("$.requestedBy.id").value(
                        JsonPath.<String>read(read(theirs), "$.requestedBy.id")));
        call(maintenanceManager, put(REQUESTS + "/" + theirs),
                update.formatted(line(other, "9"), line(part, "9"), version)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        call(storekeeper, get(REQUESTS + "?mine=true"), null).andExpect(jsonPath("$.totalElements").value(1));
        step(storekeeper, theirs, "cancel", ",\"reason\":\"Found some\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED")).andExpect(jsonPath("$.endNote").value("Found some"));
    }

    @Test
    void moreThanWasOrderedOrTheSameLineTwiceIsRefusedAsAWhole() throws Exception {
        String supplier = supplier("Belts Ltd");
        String belt = part("OVR-1", "1", "5", "0", "0");
        String seal = part("OVR-2", "1", "5", "0", "0");
        String request = ordered(supplier, line(belt, "5"), line(seal, "5"));

        step(storekeeper, request, "receipts", ",\"lines\":[%s,%s]".formatted(arrival(request, belt, "5", "2"),
                arrival(request, seal, "6", "2"))).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RECEIPT_EXCEEDS_ORDER"));
        step(storekeeper, request, "receipts", ",\"lines\":[%s,%s]".formatted(arrival(request, belt, "2", "2"),
                arrival(request, belt, "2", "2"))).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DUPLICATE_PART"));
        step(maintenanceManager, request, "receipts", ",\"lines\":[%s]".formatted(arrival(request, belt, "5", "2")))
                .andExpect(status().isForbidden());

        // Nothing of the refused deliveries was booked.
        for (String part : List.of(belt, seal)) {
            call(storekeeper, get(PARTS + "/" + part), null).andExpect(jsonPath("$.quantityOnHand").value(0))
                    .andExpect(jsonPath("$.quantityOnOrder").value(5));
        }
        step(storekeeper, request, "close", "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CLOSING_REASON_REQUIRED"));
        step(storekeeper, request, "close", ",\"reason\":\"Discontinued\"").andExpect(status().isOk());
        call(storekeeper, get(PARTS + "/" + belt), null).andExpect(jsonPath("$.quantityOnOrder").value(0));
    }

    /** Two people, or one with a double click, book the same delivery at the same moment: it counts once. */
    @Test
    void twoReceiptsAtTheSameMomentBookTheDeliveryOnce() throws Exception {
        String belt = part("TWO-1", "1", "5", "0", "0");
        String request = ordered(supplier("Twice Ltd"), line(belt, "5"));
        String body = "{\"version\":%s,\"lines\":[%s]}".formatted(
                JsonPath.read(read(request), "$.version").toString(), arrival(request, belt, "2", "3"));
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> receive = () -> {
            start.await();
            return call(storekeeper, post(REQUESTS + "/" + request + "/receipts"), body).andReturn().getResponse()
                    .getStatus();
        };
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> first = pool.submit(receive);
            Future<Integer> second = pool.submit(receive);
            start.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(200, 409);
        }
        call(storekeeper, get(PARTS + "/" + belt), null).andExpect(jsonPath("$.quantityOnHand").value(2));
        call(storekeeper, get(PARTS + "/" + belt + "/movements"), null)
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void requestsAreFoundByNumberTextSupplierPartAndStatus() throws Exception {
        String supplier = supplier("Hydraulics 100%");
        String seal = part("FND-1", "1", "5", "0", "1");
        String request = id(draft(storekeeper, supplier, line(seal, "5")).andExpect(status().isCreated()));
        draft(storekeeper, null, line(part("FND-2", "1", "5", "0", "1"), "1")).andExpect(status().isCreated());

        for (String query : List.of("q=PR-000001", "q=pr1", "q=1", "q=lics 100%25", "supplierId=" + supplier,
                "partId=" + seal)) {
            call(storekeeper, get(java.net.URI.create((REQUESTS + "?" + query).replace(" ", "%20"))), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content[*].id", contains(request)));
        }
        call(storekeeper, get(REQUESTS + "?q=running"), null).andExpect(jsonPath("$.totalElements").value(2));
        call(storekeeper, get(REQUESTS + "?status=DRAFT&status=SUBMITTED"), null)
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].numberLabel").value("PR-000002"))
                .andExpect(jsonPath("$.content[1].firstPartName").value("Part FND-1"))
                .andExpect(jsonPath("$.content[1].supplier.name").value("Hydraulics 100%"));
        call(storekeeper, get(REQUESTS + "?status=APPROVED"), null).andExpect(jsonPath("$.totalElements").value(0));
        call(storekeeper, get(REQUESTS + "?status=NOPE"), null).andExpect(status().isBadRequest());
    }

    @Test
    void suppliersAreUniqueSearchableAndDeactivatedInsteadOfDeleted() throws Exception {
        String supplier = id(call(storekeeper, post(SUPPLIERS), """
                {"name":" Bearings & Co ","contactName":"Nimal Perera","email":"sales@bearings.example",\
                "phone":"+94 11 234 5678"}""").andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Bearings & Co")).andExpect(jsonPath("$.active").value(true)));
        call(storekeeper, post(SUPPLIERS), "{\"name\":\"BEARINGS & CO\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SUPPLIER_NAME_TAKEN"));
        call(storekeeper, post(SUPPLIERS), "{\"name\":\"X\",\"email\":\"not an address\"}")
                .andExpect(status().isBadRequest());
        call(maintenanceManager, post(SUPPLIERS), "{\"name\":\"Mine\"}").andExpect(status().isForbidden());
        call(maintenanceManager, get(SUPPLIERS + "?q=nimal"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", contains(supplier)));
        String changes = "{\"name\":\"Bearings & Co\",\"contactName\":\"Kamal Silva\",\"version\":0}";
        call(storekeeper, put(SUPPLIERS + "/" + supplier), changes).andExpect(status().isOk())
                .andExpect(jsonPath("$.contactName").value("Kamal Silva"))
                .andExpect(jsonPath("$.email").doesNotExist());
        // The same change sent again was made on an old copy.
        call(storekeeper, put(SUPPLIERS + "/" + supplier), changes).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));

        String belt = part("SUP-1", "1", "5", "0", "1");
        String bought = """
                {"partNumber":"SUP-1","name":"Belt","unit":"EA","active":true,"minimumStock":1,"maximumStock":%s,\
                "preferredSupplierId":"%s","version":%s}""";
        call(storekeeper, put(PARTS + "/" + belt), bought.formatted("5", supplier, version(belt)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.preferredSupplier.name").value("Bearings & Co"));
        call(storekeeper, put(PARTS + "/" + belt), bought.formatted("0.5", supplier, version(belt)))
                .andExpect(status().isBadRequest());
        String approved = id(draft(storekeeper, supplier, line(belt, "5")).andExpect(status().isCreated()));
        step(storekeeper, approved, "submit", "").andExpect(status().isOk());
        step(factoryManager, approved, "approve", "").andExpect(status().isOk());

        call(storekeeper, post(SUPPLIERS + "/" + supplier + "/deactivate"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        // It stays where it was, but nothing new is bought there.
        call(storekeeper, put(PARTS + "/" + belt), bought.formatted("6", supplier, version(belt)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.preferredSupplier.active").value(false));
        draft(storekeeper, supplier, line(belt, "5")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SUPPLIER_INACTIVE"));
        step(storekeeper, approved, "order", ",\"supplierId\":\"%s\"".formatted(supplier))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("SUPPLIER_INACTIVE"));
        draft(storekeeper, UUID.randomUUID().toString(), line(belt, "5"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("UNKNOWN_SUPPLIER"));

        call(storekeeper, get(SUPPLIERS + "?active=true"), null).andExpect(jsonPath("$.totalElements").value(0));
        call(storekeeper, post(SUPPLIERS + "/" + supplier + "/activate"), null).andExpect(status().isOk());
        step(storekeeper, approved, "order", ",\"supplierId\":\"%s\"".formatted(supplier)).andExpect(status().isOk());
        assertThat(jdbc.queryForList("""
                select action from audit_log where organization_id = ? and entity_type = 'SUPPLIER'
                order by created_at, id""", String.class, organization))
                .containsExactlyInAnyOrder("SUPPLIER_CREATED", "SUPPLIER_UPDATED", "SUPPLIER_DEACTIVATED",
                        "SUPPLIER_ACTIVATED");
    }

    String version(String part) throws Exception {
        return JsonPath.read(body(call(storekeeper, get(PARTS + "/" + part), null)), "$.version").toString();
    }

    @Test
    void theDatabaseRefusesWhatTheApplicationNeverDoes() throws Exception {
        String request = ordered(supplier("Safe Ltd"), line(part("DB-1", "1", "5", "0", "1"), "5"));
        UUID id = UUID.fromString(request);
        assertThatThrownBy(() -> jdbc.update("update purchase_request set decided_by = requested_by where id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                update purchase_request_line set quantity_received = quantity + 1 where purchase_request_id = ?""", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                insert into supplier (id, created_at, updated_at, organization_id, name)
                values (gen_random_uuid(), now(), now(), ?, 'SAFE LTD')""", organization))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
