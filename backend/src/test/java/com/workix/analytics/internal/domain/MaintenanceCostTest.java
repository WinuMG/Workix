package com.workix.analytics.internal.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MaintenanceCostTest {

    @Test
    void partsPlusLaborHoursTimesTheRate() {
        // 3.25 h x 12.50 = 40.625, rounded to 40.63; with 30.00 of parts 70.63.
        MaintenanceCost cost = MaintenanceCost.ofOrder(new BigDecimal("3.25"), new BigDecimal("12.50"),
                new BigDecimal("30.00"));

        assertThat(cost.laborCost()).isEqualByComparingTo("40.63");
        assertThat(cost.total()).isEqualByComparingTo("70.63");
    }

    @Test
    void theTotalIsTheSumOfWhatTheOrdersShow() {
        MaintenanceCost order = MaintenanceCost.ofOrder(new BigDecimal("0.25"), new BigDecimal("12.50"),
                BigDecimal.ZERO);

        MaintenanceCost both = order.plus(order);

        assertThat(order.total()).isEqualByComparingTo("3.13");
        assertThat(both.workOrders()).isEqualTo(2);
        assertThat(both.laborHours()).isEqualByComparingTo("0.50");
        assertThat(both.total()).isEqualByComparingTo("6.26");
    }
}
