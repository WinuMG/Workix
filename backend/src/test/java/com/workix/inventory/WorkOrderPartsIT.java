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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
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
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Parts on work orders from start to finish (US-09.2): reserve, issue and return, who may do it, release of what is
 * left when the order is closed or cancelled, and simultaneous requests for the last items.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class WorkOrderPartsIT {

    static final String PATH = "/api/v1/work-order-parts";

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    UUID organization;
    UserAccount managerAccount;
    UserAccount raviAccount;
    UserAccount nimalAccount;
    UserAccount storekeeperAccount;
    String manager;
    String ravi;
    String nimal;
    String storekeeper;
    String equipment;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = UUID.randomUUID();
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        raviAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        nimalAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        storekeeperAccount = testUsers.create(organization, "INVENTORY_MANAGER");
        logInEveryone();
        equipment = id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PMP-%s","name":"Cooling pump","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8))).andExpect(status().isCreated()));
    }

    void logInEveryone() throws Exception {
        manager = logIn(managerAccount);
        ravi = logIn(raviAccount);
        nimal = logIn(nimalAccount);
        storekeeper = logIn(storekeeperAccount);
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    /** A part with {@code onHand} in stock at 10.00 each. */
    String part(String onHand) throws Exception {
        return id(call(storekeeper, post("/api/v1/parts"), """
                {"partNumber":"BRG-%s","name":"Ball bearing","unit":"EA","openingQuantity":%s,"openingUnitCost":10}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8), onHand)).andExpect(status().isCreated()));
    }

    String partNumber(String part) throws Exception {
        return JsonPath.read(readPart(part), "$.partNumber");
    }

    String readPart(String part) throws Exception {
        return body(call(storekeeper, get("/api/v1/parts/" + part), null).andExpect(status().isOk()));
    }

    BigDecimal stock(String part, String field) throws Exception {
        return new BigDecimal(JsonPath.read(readPart(part), "$." + field).toString());
    }

    /** An order led by Ravi. */
    String order() throws Exception {
        return id(call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Replace bearing","priority":"HIGH",\
                "assignment":{"leadTechnicianId":"%s"}}""".formatted(equipment, raviAccount.getId()))
                .andExpect(status().isCreated()));
    }

    long orderVersion(String order) throws Exception {
        return ((Number) JsonPath.read(body(call(manager, get("/api/v1/work-orders/" + order), null)), "$.version"))
                .longValue();
    }

    ResultActions add(String token, String order, String part, String quantity, boolean reserve) throws Exception {
        return call(token, post(PATH), """
                {"workOrderId":"%s","partId":"%s","quantity":%s,"reserve":%s}"""
                .formatted(order, part, quantity, reserve));
    }

    ResultActions act(String token, String line, String action, String quantity) throws Exception {
        return call(token, post(PATH + "/" + line + "/" + action), "{\"quantity\":%s}".formatted(quantity));
    }

    BigDecimal line(String line, String field) throws Exception {
        return new BigDecimal(JsonPath.read(body(call(manager, get(PATH + "/" + line), null)
                .andExpect(status().isOk())), "$." + field).toString());
    }

    @Test
    void partsAreReservedIssuedAndReturned() throws Exception {
        String part = part("5");
        String order = order();

        String line = id(add(ravi, order, part, "3", true)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantityRequired").value(3))
                .andExpect(jsonPath("$.quantityReserved").value(3))
                .andExpect(jsonPath("$.part.quantityAvailable").value(2))
                .andExpect(jsonPath("$.workOrder.numberLabel").value("WO-000001")));

        // Three come out of the reservation, one from free stock.
        act(ravi, line, "issue", "4")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityReserved").value(0))
                .andExpect(jsonPath("$.quantityIssued").value(4))
                .andExpect(jsonPath("$.quantityInUse").value(4))
                .andExpect(jsonPath("$.issuedCost").value(40))
                .andExpect(jsonPath("$.part.quantityOnHand").value(1))
                .andExpect(jsonPath("$.part.quantityReserved").value(0));
        act(ravi, line, "return", "1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityReturned").value(1))
                .andExpect(jsonPath("$.quantityInUse").value(3))
                .andExpect(jsonPath("$.issuedCost").value(30))
                .andExpect(jsonPath("$.part.quantityOnHand").value(2));
        act(ravi, line, "return", "4")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RETURN_EXCEEDS_ISSUED"));

        call(storekeeper, get("/api/v1/parts/" + part + "/movements"), null)
                .andExpect(jsonPath("$.content[0].type").value("RETURN"))
                .andExpect(jsonPath("$.content[0].workOrder.numberLabel").value("WO-000001"))
                .andExpect(jsonPath("$.content[1].type").value("ISSUE"))
                .andExpect(jsonPath("$.content[1].quantity").value(-4));
        call(manager, get(PATH + "?workOrderId=" + order), null)
                .andExpect(jsonPath("$.totalElements").value(1));
        call(storekeeper, get(PATH + "?partId=" + part), null)
                .andExpect(jsonPath("$.content[0].id").value(line));
    }

    @Test
    void nobodyGetsMoreThanIsAvailable() throws Exception {
        String part = part("5");
        String order = order();

        add(ravi, order, part, "6", true)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("STOCK_INSUFFICIENT"));
        String line = id(add(ravi, order, part, "6", false)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantityReserved").value(0))
                .andExpect(jsonPath("$.shortfall").value(6)));
        act(ravi, line, "reserve", "5").andExpect(status().isOk()).andExpect(jsonPath("$.shortfall").value(1));
        act(ravi, line, "reserve", "1")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("STOCK_INSUFFICIENT"));
        act(ravi, line, "release", "2").andExpect(status().isOk()).andExpect(jsonPath("$.quantityReserved").value(3));
        call(ravi, post(PATH + "/" + line + "/release"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityReserved").value(0))
                .andExpect(jsonPath("$.part.quantityAvailable").value(5));
    }

    @Test
    void onlyTheLeadOrAManagerChangesAnOrdersParts() throws Exception {
        String part = part("5");
        String order = order();

        add(nimal, order, part, "1", true).andExpect(status().isForbidden());
        add(storekeeper, order, part, "1", true).andExpect(status().isForbidden());
        String line = id(add(manager, order, part, "1", true).andExpect(status().isCreated()));
        act(nimal, line, "issue", "1").andExpect(status().isForbidden());
        // Everyone who sees stock sees the lines.
        call(storekeeper, get(PATH + "/" + line), null).andExpect(status().isOk());
        add(ravi, UUID.randomUUID().toString(), part, "1", true)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_WORK_ORDER"));
        add(ravi, order, UUID.randomUUID().toString(), "1", true)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_PART"));
    }

    @Test
    void anOrderWithPartsOutCannotBeCancelledAndCancellingReleasesItsReservations() throws Exception {
        String part = part("5");
        String order = order();
        String line = id(add(ravi, order, part, "3", true).andExpect(status().isCreated()));
        act(ravi, line, "issue", "1").andExpect(status().isOk());
        String cancel = "{\"reason\":\"Not needed\",\"version\":%d}";

        call(manager, post("/api/v1/work-orders/" + order + "/cancel"), cancel.formatted(orderVersion(order)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PARTS_NOT_SETTLED"))
                .andExpect(jsonPath("$.detail").value("Return these parts or record them as consumed before "
                        + "cancelling: 1 EA " + partNumber(part) + " Ball bearing."));

        act(ravi, line, "return", "1").andExpect(status().isOk());
        call(manager, post("/api/v1/work-orders/" + order + "/cancel"), cancel.formatted(orderVersion(order)))
                .andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(15)).until(() -> line(line, "quantityReserved").signum() == 0);
        assertThat(stock(part, "quantityReserved")).isZero();
        assertThat(stock(part, "quantityAvailable")).isEqualByComparingTo("5");
        act(ravi, line, "issue", "1")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("WORK_ORDER_NOT_OPEN_FOR_PARTS"));
    }

    @Test
    void closingTheOrderReleasesWhatWasNotUsed() throws Exception {
        String part = part("5");
        String order = order();
        String line = id(add(ravi, order, part, "3", true).andExpect(status().isCreated()));
        String orders = "/api/v1/work-orders/" + order;

        call(ravi, post(orders + "/start"), "{\"version\":%d}".formatted(orderVersion(order)))
                .andExpect(status().isOk());
        act(ravi, line, "issue", "1").andExpect(status().isOk());
        call(ravi, post(orders + "/labor"), "{\"workDate\":\"2026-11-02\",\"hours\":1}").andExpect(status().isOk());
        call(ravi, post(orders + "/complete"), """
                {"workNotes":"Bearing replaced","partsUsed":"1 bearing","version":%d}""".formatted(orderVersion(order)))
                .andExpect(status().isOk());
        // Completed orders keep their reservation for rework until they are verified.
        assertThat(line(line, "quantityReserved")).isEqualByComparingTo("2");
        call(manager, post(orders + "/verify"), "{\"version\":%d}".formatted(orderVersion(order)))
                .andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(15)).until(() -> line(line, "quantityReserved").signum() == 0);
        assertThat(stock(part, "quantityOnHand")).isEqualByComparingTo("4");
        assertThat(stock(part, "quantityReserved")).isZero();
        assertThat(line(line, "quantityInUse")).isEqualByComparingTo("1");
    }

    @Test
    void aLineAddedByMistakeIsRemovedUnlessPartsWereIssued() throws Exception {
        String part = part("5");
        String order = order();
        String line = id(add(ravi, order, part, "2", true).andExpect(status().isCreated()));

        call(ravi, delete(PATH + "/" + line), null).andExpect(status().isNoContent());
        assertThat(stock(part, "quantityReserved")).isZero();
        call(ravi, get(PATH + "/" + line), null).andExpect(status().isNotFound());

        String issued = id(add(ravi, order, part, "1", true).andExpect(status().isCreated()));
        act(ravi, issued, "issue", "1").andExpect(status().isOk());
        call(ravi, delete(PATH + "/" + issued), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PART_ALREADY_ISSUED"));
    }

    @Test
    void twoPeopleCannotBothTakeTheLastItem() throws Exception {
        String part = part("1");
        String first = id(add(ravi, order(), part, "1", false).andExpect(status().isCreated()));
        String second = id(add(manager, order(), part, "1", false).andExpect(status().isCreated()));

        List<Integer> statuses = simultaneously(List.of(
                () -> act(ravi, first, "reserve", "1").andReturn().getResponse().getStatus(),
                () -> act(manager, second, "reserve", "1").andReturn().getResponse().getStatus()));

        assertThat(statuses).containsExactlyInAnyOrder(200, 422);
        assertThat(stock(part, "quantityReserved")).isEqualByComparingTo("1");
        assertThat(stock(part, "quantityAvailable")).isZero();
    }

    @Test
    void manySimultaneousRequestsNeverTakeMoreThanIsInStock() throws Exception {
        String part = part("5");
        // One order reserves, the other has nothing reserved, so each of its issues takes free stock too.
        String reserving = id(add(manager, order(), part, "1", false).andExpect(status().isCreated()));
        String issuing = id(add(manager, order(), part, "1", false).andExpect(status().isCreated()));

        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String line = i % 2 == 0 ? reserving : issuing;
            String action = i % 2 == 0 ? "reserve" : "issue";
            requests.add(() -> act(manager, line, action, "1").andReturn().getResponse().getStatus());
        }
        List<Integer> statuses = simultaneously(requests);

        assertThat(statuses).filteredOn(code -> code == 200).hasSize(5);
        assertThat(statuses).filteredOn(code -> code == 422).hasSize(7);
        BigDecimal reserved = line(reserving, "quantityReserved");
        BigDecimal issued = line(issuing, "quantityIssued");
        assertThat(reserved.add(issued)).isEqualByComparingTo("5");
        assertThat(stock(part, "quantityReserved")).isEqualByComparingTo(reserved);
        assertThat(stock(part, "quantityOnHand")).isEqualByComparingTo(new BigDecimal("5").subtract(issued));
        assertThat(stock(part, "quantityAvailable")).isZero();
    }

    /** Starts every request at the same moment and returns their HTTP statuses. */
    static List<Integer> simultaneously(List<Callable<Integer>> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            CountDownLatch ready = new CountDownLatch(requests.size());
            List<Future<Integer>> results = new ArrayList<>();
            for (Callable<Integer> request : requests) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    ready.await();
                    return request.call();
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }
}
