package com.workix.inventory.internal.domain;

import com.workix.shared.error.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SparePartTest {

    static SparePart bearing(String minimumStock) {
        return new SparePart(new PartDetails(" brg-6204 ", "Ball bearing 6204", null, "Bearings", "ea", null,
                new BigDecimal(minimumStock), null, true, true));
    }

    static BigDecimal qty(String value) {
        return new BigDecimal(value);
    }

    /** Below the minimum, not at it (FR-10), and only for an active critical spare. */
    @Test
    void aCriticalSpareIsShortBelowItsMinimum() {
        SparePart part = bearing("5");
        part.receive(qty("5"), qty("1"));
        assertThat(part.isLowStock()).isTrue();
        assertThat(part.isCriticallyShort()).isFalse();

        part.reserve(qty("0.5"));
        assertThat(part.isCriticallyShort()).isTrue();

        part.change(new PartDetails("BRG-6204", "Ball bearing 6204", null, null, "EA", null, qty("5"), null, true,
                false));
        assertThat(part.isCriticallyShort()).isFalse();
    }

    @Test
    void partNumbersAndUnitsAreStoredInUpperCase() {
        SparePart part = bearing("0");
        assertThat(part.getPartNumber()).isEqualTo("BRG-6204");
        assertThat(part.getUnit()).isEqualTo("EA");
        assertThat(part.getQuantityOnHand()).isEqualByComparingTo("0");
    }

    @Test
    void receiptsKeepAMovingWeightedAverageCost() {
        SparePart part = bearing("0");
        part.receive(qty("10"), qty("5.00"));
        assertThat(part.getAverageUnitCost()).isEqualByComparingTo("5.0000");

        // (10 * 5.00 + 30 * 7.00) / 40 = 6.50
        part.receive(qty("30"), qty("7.00"));
        assertThat(part.getQuantityOnHand()).isEqualByComparingTo("40");
        assertThat(part.getAverageUnitCost()).isEqualByComparingTo("6.5000");
        assertThat(part.stockValue()).isEqualByComparingTo("260.00");

        // (40 * 6.50 + 3 * 1.00) / 43 = 6.1163 (rounded half up to four decimals)
        part.receive(qty("3"), qty("1.00"));
        assertThat(part.getAverageUnitCost()).isEqualByComparingTo("6.1163");
    }

    @Test
    void reservedStockIsNotAvailableToOthers() {
        SparePart part = bearing("0");
        part.receive(qty("5"), qty("2"));
        part.reserve(qty("3"));

        assertThat(part.available()).isEqualByComparingTo("2");
        assertThatThrownBy(() -> part.reserve(qty("2.001")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Not enough BRG-6204 in stock to reserve 2.001 EA: 2 EA available.");
        part.release(qty("3"));
        assertThat(part.available()).isEqualByComparingTo("5");
        assertThatThrownBy(() -> part.release(qty("1"))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void issuingTakesTheReservationFirstThenFreeStock() {
        SparePart part = bearing("0");
        part.receive(qty("10"), qty("4.00"));
        part.reserve(qty("3"));

        BigDecimal cost = part.issue(qty("5"), qty("3"));

        assertThat(cost).isEqualByComparingTo("20.00");
        assertThat(part.getQuantityOnHand()).isEqualByComparingTo("5");
        assertThat(part.getQuantityReserved()).isEqualByComparingTo("0");
        assertThatThrownBy(() -> part.issue(qty("6"), qty("0"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> part.issue(qty("1"), qty("2"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void adjustmentsCannotTakeReservedStockOrGoBelowZero() {
        SparePart part = bearing("0");
        part.receive(qty("4"), qty("1"));
        part.reserve(qty("3"));

        assertThatThrownBy(() -> part.adjust(qty("-2"))).isInstanceOf(BusinessRuleException.class);
        part.adjust(qty("-1"));
        part.adjust(qty("2.5"));
        assertThat(part.getQuantityOnHand()).isEqualByComparingTo("5.5");
        assertThat(part.getAverageUnitCost()).isEqualByComparingTo("1");
        assertThatThrownBy(() -> part.adjust(BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void returnsCountIntoTheAverageAtTheirIssueCost() {
        SparePart part = bearing("0");
        part.receive(qty("10"), qty("10"));
        part.giveBack(qty("10"), qty("20"));
        assertThat(part.getAverageUnitCost()).isEqualByComparingTo("15");
    }

    @Test
    void lowStockMeansAvailableAtOrBelowTheMinimum() {
        SparePart part = bearing("2");
        assertThat(part.isLowStock()).isTrue();
        part.receive(qty("5"), qty("1"));
        assertThat(part.isLowStock()).isFalse();
        part.reserve(qty("3"));
        assertThat(part.isLowStock()).isTrue();
    }

    @Test
    void deactivatedPartsGetNoNewStockOrReservations() {
        SparePart part = bearing("0");
        part.receive(qty("5"), qty("1"));
        part.reserve(qty("2"));
        part.change(new PartDetails("BRG-6204", "Ball bearing 6204", null, null, "EA", null, null, null, false, false));

        assertThatThrownBy(() -> part.receive(qty("1"), qty("1"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> part.reserve(qty("1"))).isInstanceOf(BusinessRuleException.class);
        assertThat(part.isLowStock()).isFalse();
        // What was reserved before can still be issued.
        part.issue(qty("2"), qty("2"));
        assertThatThrownBy(() -> part.issue(qty("1"), qty("0"))).isInstanceOf(BusinessRuleException.class);
    }
}
