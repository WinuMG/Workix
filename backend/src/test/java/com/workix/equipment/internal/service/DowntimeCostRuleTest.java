package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentDowntimeCost.DowntimeCost;
import com.workix.equipment.EquipmentDowntimeCost.Source;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** FR-02: equipment rate, then department rate, then organization default. */
class DowntimeCostRuleTest {

    private static final BigDecimal EQUIPMENT = new BigDecimal("4200.00");
    private static final BigDecimal DEPARTMENT = new BigDecimal("1500.00");
    private static final BigDecimal ORGANIZATION = new BigDecimal("900.00");

    @Test
    void theEquipmentsOwnRateWins() {
        assertThat(DowntimeCostRule.resolve(EQUIPMENT, DEPARTMENT, ORGANIZATION))
                .isEqualTo(new DowntimeCost(EQUIPMENT, Source.EQUIPMENT));
    }

    @Test
    void withoutOneTheDepartmentRateApplies() {
        assertThat(DowntimeCostRule.resolve(null, DEPARTMENT, ORGANIZATION))
                .isEqualTo(new DowntimeCost(DEPARTMENT, Source.DEPARTMENT));
    }

    @Test
    void otherwiseTheOrganizationDefaultApplies() {
        assertThat(DowntimeCostRule.resolve(null, null, ORGANIZATION))
                .isEqualTo(new DowntimeCost(ORGANIZATION, Source.ORGANIZATION));
    }

    @Test
    void aZeroRateIsARateNotAGap() {
        assertThat(DowntimeCostRule.resolve(BigDecimal.ZERO, DEPARTMENT, ORGANIZATION).source())
                .isEqualTo(Source.EQUIPMENT);
    }
}
