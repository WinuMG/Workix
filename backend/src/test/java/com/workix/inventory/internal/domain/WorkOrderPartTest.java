package com.workix.inventory.internal.domain;

import com.workix.shared.error.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkOrderPartTest {

    static BigDecimal qty(String value) {
        return new BigDecimal(value);
    }

    WorkOrderPart line() {
        return new WorkOrderPart(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    }

    @Test
    void theShortfallIsWhatIsNeitherReservedNorIssued() {
        WorkOrderPart line = line();
        line.require(qty("4"));
        assertThat(line.shortfall()).isEqualByComparingTo("4");

        line.reserved(qty("1"));
        assertThat(line.shortfall()).isEqualByComparingTo("3");

        line.issued(qty("2"), line.fromReservation(qty("2")), qty("10"));
        assertThat(line.getQuantityReserved()).isEqualByComparingTo("0");
        assertThat(line.inUse()).isEqualByComparingTo("2");
        assertThat(line.shortfall()).isEqualByComparingTo("2");
    }

    @Test
    void reservingOrIssuingMoreRaisesWhatIsRequired() {
        WorkOrderPart line = line();
        line.require(qty("1"));
        line.reserved(qty("3"));
        assertThat(line.getQuantityRequired()).isEqualByComparingTo("3");
        line.issued(qty("5"), line.fromReservation(qty("5")), qty("25"));
        assertThat(line.getQuantityRequired()).isEqualByComparingTo("5");
    }

    @Test
    void returnsGoBackAtWhatTheOrderPaidAndClearItsCost() {
        WorkOrderPart line = line();
        line.issued(qty("2"), BigDecimal.ZERO, qty("10.00"));
        line.issued(qty("1"), BigDecimal.ZERO, qty("8.00"));
        // 18.00 for 3: 6.00 each.
        assertThat(line.returnUnitCost(qty("1"))).isEqualByComparingTo("6.0000");

        line.returned(qty("1"));
        assertThat(line.getIssuedCost()).isEqualByComparingTo("12.00");
        line.returned(qty("2"));
        assertThat(line.getIssuedCost()).isEqualByComparingTo("0.00");
        assertThat(line.inUse()).isEqualByComparingTo("0");
    }

    @Test
    void moreThanIsOutCannotBeReturnedAndMoreThanIsHeldCannotBeReleased() {
        WorkOrderPart line = line();
        assertThatThrownBy(() -> line.returned(qty("1")))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("errorCode").hasToString("RETURN_EXCEEDS_ISSUED");
        line.reserved(qty("2"));
        assertThatThrownBy(() -> line.released(qty("3")))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("errorCode").hasToString("RELEASE_EXCEEDS_RESERVED");
        line.released(qty("2"));
        assertThat(line.getQuantityReserved()).isEqualByComparingTo("0");
    }
}
