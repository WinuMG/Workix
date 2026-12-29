package com.workix.inventory.internal.domain;

import com.workix.inventory.InventoryErrorCode;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.internal.domain.PurchaseRequest.Item;
import com.workix.inventory.internal.domain.PurchaseRequest.Plan;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The lifecycle of a purchase request (FR-08, US-09.4). */
class PurchaseRequestTest {

    static final Instant NOW = Instant.parse("2026-11-02T08:00:00Z");
    static final UUID REQUESTER = UUID.randomUUID();
    static final UUID MANAGER = UUID.randomUUID();
    static final UUID STORE = UUID.randomUUID();
    static final UUID SUPPLIER = UUID.randomUUID();
    static final UUID BEARING = UUID.randomUUID();
    static final UUID BELT = UUID.randomUUID();

    static Item item(UUID part, String quantity, String cost) {
        return new Item(part, new BigDecimal(quantity), new BigDecimal(cost));
    }

    static Plan plan(Item... items) {
        return new Plan(SUPPLIER, " Low stock ", null, List.of(items));
    }

    static PurchaseRequest draft(PurchaseOrigin origin) {
        PurchaseRequest request = new PurchaseRequest(7, origin, REQUESTER,
                plan(item(BEARING, "10", "5"), item(BELT, "2", "14.20")));
        request.getLines().forEach(line -> ReflectionTestUtils.setField(line, "id", UUID.randomUUID()));
        return request;
    }

    /** A request that took the steps to {@code status}. */
    static PurchaseRequest in(PurchaseRequestStatus status) {
        PurchaseRequest request = draft(PurchaseOrigin.MANUAL);
        if (status == PurchaseRequestStatus.DRAFT) {
            return request;
        }
        if (status == PurchaseRequestStatus.CANCELLED) {
            request.cancel(REQUESTER, null, NOW);
            return request;
        }
        request.submit(REQUESTER, NOW);
        if (status == PurchaseRequestStatus.SUBMITTED) {
            return request;
        }
        if (status == PurchaseRequestStatus.REJECTED) {
            request.reject(MANAGER, "Too expensive", NOW);
            return request;
        }
        request.approve(MANAGER, null, NOW);
        if (status == PurchaseRequestStatus.APPROVED) {
            return request;
        }
        request.order(SUPPLIER, "PO-1", null, STORE, NOW);
        if (status == PurchaseRequestStatus.ORDERED) {
            return request;
        }
        receive(request, BEARING, "4");
        if (status == PurchaseRequestStatus.PARTIALLY_RECEIVED) {
            return request;
        }
        receive(request, BEARING, "6");
        receive(request, BELT, "2");
        if (status == PurchaseRequestStatus.CLOSED) {
            request.close(STORE, null, NOW);
        }
        return request;
    }

    static void receive(PurchaseRequest request, UUID part, String quantity) {
        request.receive(line(request, part).getId(), new BigDecimal(quantity));
        request.received(NOW);
    }

    static PurchaseRequestLine line(PurchaseRequest request, UUID part) {
        return request.getLines().stream().filter(line -> line.getPartId().equals(part)).findFirst().orElseThrow();
    }

    static void refused(InventoryErrorCode code, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessRuleException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    @ParameterizedTest
    @EnumSource(PurchaseRequestStatus.class)
    void everyStatusIsReachedByItsSteps(PurchaseRequestStatus status) {
        assertThat(in(status).getStatus()).isEqualTo(status);
    }

    @ParameterizedTest
    @EnumSource(PurchaseRequestStatus.class)
    void stepsOutOfOrderAreRefused(PurchaseRequestStatus status) {
        if (status != PurchaseRequestStatus.DRAFT) {
            impossible(() -> in(status).submit(REQUESTER, NOW));
            impossible(() -> in(status).change(plan(item(BELT, "1", "1"))));
        }
        if (status != PurchaseRequestStatus.SUBMITTED) {
            impossible(() -> in(status).approve(MANAGER, null, NOW));
            impossible(() -> in(status).reject(MANAGER, "No", NOW));
        }
        if (status != PurchaseRequestStatus.APPROVED) {
            impossible(() -> in(status).order(SUPPLIER, null, null, STORE, NOW));
        }
        if (!status.isOnOrder()) {
            impossible(() -> in(status).requireReceivable());
        }
        if (!List.of(PurchaseRequestStatus.DRAFT, PurchaseRequestStatus.SUBMITTED, PurchaseRequestStatus.APPROVED)
                .contains(status)) {
            impossible(() -> in(status).cancel(REQUESTER, null, NOW));
        }
        if (!status.isOnOrder() && status != PurchaseRequestStatus.RECEIVED) {
            impossible(() -> in(status).close(STORE, "Done", NOW));
        }
    }

    static void impossible(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void aPartNobodyBoughtYetIsMissingFromTheTotal() {
        PurchaseRequest request = new PurchaseRequest(8, PurchaseOrigin.MANUAL, REQUESTER,
                plan(item(BEARING, "10", "5"), item(BELT, "2", "0")));

        assertThat(request.estimatedTotal()).isEqualByComparingTo("50");
        assertThat(request.unpricedParts()).isEqualTo(1);
    }

    @Test
    void theTotalIsWhatTheLinesShouldCost() {
        PurchaseRequest request = draft(PurchaseOrigin.MANUAL);
        assertThat(request.estimatedTotal()).isEqualByComparingTo("78.40");
        assertThat(request.unpricedParts()).isZero();
        assertThat(request.numberLabel()).isEqualTo("PR-000007");
        assertThat(request.getReason()).isEqualTo("Low stock");
    }

    @Test
    void nobodyDecidesAboutTheirOwnRequest() {
        PurchaseRequest request = in(PurchaseRequestStatus.SUBMITTED);
        refused(InventoryErrorCode.OWN_PURCHASE_REQUEST, () -> request.approve(REQUESTER, null, NOW));
        refused(InventoryErrorCode.OWN_PURCHASE_REQUEST, () -> request.reject(REQUESTER, "No", NOW));
        assertThat(request.getStatus()).isEqualTo(PurchaseRequestStatus.SUBMITTED);
    }

    /** An inventory manager may submit someone's draft, but then cannot approve it either. */
    @Test
    void whoeverSubmittedARequestDoesNotDecideAboutIt() {
        PurchaseRequest request = draft(PurchaseOrigin.MANUAL);
        request.submit(STORE, NOW);
        assertThat(request.getRequestedBy()).isEqualTo(REQUESTER);
        refused(InventoryErrorCode.OWN_PURCHASE_REQUEST, () -> request.approve(STORE, null, NOW));
    }

    /** The manager who accepted the recommendation can still approve what the store made of it. */
    @Test
    void whoeverSubmitsARecommendedDraftBecomesItsRequester() {
        PurchaseRequest request = draft(PurchaseOrigin.RECOMMENDATION);
        request.submit(STORE, NOW);
        assertThat(request.getRequestedBy()).isEqualTo(STORE);
        request.approve(REQUESTER, " Go ahead ", NOW);
        assertThat(request.getDecisionNote()).isEqualTo("Go ahead");
    }

    @Test
    void deliveriesAddUpUntilEverythingIsHere() {
        PurchaseRequest request = in(PurchaseRequestStatus.ORDERED);
        receive(request, BEARING, "4");
        assertThat(request.getStatus()).isEqualTo(PurchaseRequestStatus.PARTIALLY_RECEIVED);
        assertThat(line(request, BEARING).outstanding()).isEqualByComparingTo("6");

        refused(InventoryErrorCode.RECEIPT_EXCEEDS_ORDER, () -> receive(request, BEARING, "6.001"));
        refused(InventoryErrorCode.UNKNOWN_PURCHASE_REQUEST_LINE,
                () -> request.receive(UUID.randomUUID(), BigDecimal.ONE));

        receive(request, BEARING, "6");
        assertThat(request.getStatus()).isEqualTo(PurchaseRequestStatus.PARTIALLY_RECEIVED);
        receive(request, BELT, "2");
        assertThat(request.getStatus()).isEqualTo(PurchaseRequestStatus.RECEIVED);
    }

    @Test
    void closingBeforeEverythingArrivedNeedsAReason() {
        for (PurchaseRequestStatus status : PurchaseRequestStatus.ON_ORDER) {
            refused(InventoryErrorCode.CLOSING_REASON_REQUIRED, () -> in(status).close(STORE, " ", NOW));
        }
        PurchaseRequest never = in(PurchaseRequestStatus.ORDERED);
        never.close(STORE, "Supplier stopped trading", NOW);
        assertThat(never.isWithdrawn()).as("nothing arrived").isTrue();
        PurchaseRequest partly = in(PurchaseRequestStatus.PARTIALLY_RECEIVED);
        partly.close(STORE, "The rest is discontinued", NOW);
        assertThat(partly.isWithdrawn()).isFalse();
        assertThat(in(PurchaseRequestStatus.CLOSED).isWithdrawn()).isFalse();
        assertThat(in(PurchaseRequestStatus.REJECTED).isWithdrawn()).isTrue();
    }

    /** The line of a part that stays is the same line, so its row is updated instead of written twice. */
    @Test
    void editingKeepsTheLinesOfPartsThatStay() {
        PurchaseRequest request = draft(PurchaseOrigin.MANUAL);
        PurchaseRequestLine belt = line(request, BELT);
        UUID filter = UUID.randomUUID();

        request.change(plan(item(filter, "1", "3"), item(BELT, "5", "14")));

        assertThat(request.getLines()).extracting(PurchaseRequestLine::getPartId).containsExactly(filter, BELT);
        assertThat(line(request, BELT)).isSameAs(belt);
        assertThat(belt.getQuantity()).isEqualByComparingTo("5");
    }

    @Test
    void aPartIsOnARequestOnlyOnce() {
        refused(InventoryErrorCode.DUPLICATE_PART, () -> plan(item(BELT, "1", "1"), item(BELT, "2", "1")));
        assertThatThrownBy(PurchaseRequestTest::plan).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PurchaseRequest(1, PurchaseOrigin.MANUAL, REQUESTER, plan(item(BELT, "0", "1"))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
