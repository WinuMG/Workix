package com.workix.analytics.internal.domain;

import java.math.BigDecimal;

/**
 * What maintenance work cost (US-12.1): the parts issued at their weighted average cost, plus labor hours × the
 * organization's labor rate.
 */
public record MaintenanceCost(int workOrders, BigDecimal laborHours, BigDecimal laborCost, BigDecimal partsCost) {

    public static final MaintenanceCost NONE = new MaintenanceCost(0, Amounts.money(BigDecimal.ZERO),
            Amounts.money(BigDecimal.ZERO), Amounts.money(BigDecimal.ZERO));

    /** The cost of one work order. */
    public static MaintenanceCost ofOrder(BigDecimal laborHours, BigDecimal laborRatePerHour, BigDecimal partsCost) {
        return new MaintenanceCost(1, laborHours.setScale(2), Amounts.money(laborHours.multiply(laborRatePerHour)),
                Amounts.money(partsCost));
    }

    public BigDecimal total() {
        return laborCost.add(partsCost);
    }

    /** Labor is rounded per order, so the totals are exactly the sum of what the orders show. */
    public MaintenanceCost plus(MaintenanceCost other) {
        return new MaintenanceCost(workOrders + other.workOrders, laborHours.add(other.laborHours),
                laborCost.add(other.laborCost), partsCost.add(other.partsCost));
    }
}
