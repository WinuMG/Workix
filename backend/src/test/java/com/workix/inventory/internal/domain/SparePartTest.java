package com.workix.inventory.internal.domain;

import com.workix.shared.error.BusinessRuleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SparePartTest {

    static SparePart bearing(String minimumStock) {
        return new SparePart(new PartDetails(" brg-6204 ", "Ball bearing 6204", null, "Bearings", "ea", null,
                new BigDecimal(minimumStock), null, null, true, true, null));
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

        part.change(new PartDetails("BRG-6204", "Ball bearing 6204", null, null, "EA", null, qty("5"), null, null,
                true, false, null));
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

    static SparePart stocked(String minimum, String maximum, String reorder, String onHand) {
        SparePart part = new SparePart(new PartDetails("BRG-6204", "Ball bearing 6204", null, null, "EA", null,
                qty(minimum), maximum == null ? null : qty(maximum), reorder == null ? null : qty(reorder), true, true,
                null));
        if (qty(onHand).signum() > 0) {
            part.receive(qty(onHand), qty("1"));
        }
        return part;
    }

    /** FR-08: the maximum stock minus what is on hand and on order. */
    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "5, 20, -, 3, 0, 17",
            "5, 20, -, 3, 10, 7",
            "5, 20, -, 3, 30, 0",
            // The maximum wins over the reorder quantity.
            "5, 20, 50, 3, 0, 17",
            // Without a maximum: the reorder quantity, or what is missing up to the minimum if that is more.
            "5, -, 10, 3, 0, 10",
            "50, -, 10, 3, 0, 47",
            "5, -, -, 3, 0, 2",
            "5, -, 10, 3, 4, 6",
            "5, -, 10, 3, 10, 0"})
    void theSuggestedOrderFillsTheStoreUp(String minimum, String maximum, String reorder, String onHand,
            String onOrder, String expected) {
        assertThat(stocked(minimum, maximum, reorder, onHand).suggestedOrder(qty(onOrder)))
                .isEqualByComparingTo(expected);
    }

    @Test
    void theMaximumStockIsNotBelowTheMinimum() {
        assertThatThrownBy(() -> stocked("5", "4", null, "0")).isInstanceOf(IllegalArgumentException.class);
        assertThat(stocked("5", "5", null, "0").getMaximumStock()).isEqualByComparingTo("5");
    }

    @Test
    void deactivatedPartsGetNoNewStockOrReservations() {
        SparePart part = bearing("0");
        part.receive(qty("5"), qty("1"));
        part.reserve(qty("2"));
        part.change(new PartDetails("BRG-6204", "Ball bearing 6204", null, null, "EA", null, null, null, null,
                false, false, null));

        assertThatThrownBy(() -> part.receive(qty("1"), qty("1"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> part.reserve(qty("1"))).isInstanceOf(BusinessRuleException.class);
        assertThat(part.isLowStock()).isFalse();
        // What was reserved before can still be issued.
        part.issue(qty("2"), qty("2"));
        assertThatThrownBy(() -> part.issue(qty("1"), qty("0"))).isInstanceOf(BusinessRuleException.class);
    }
}
