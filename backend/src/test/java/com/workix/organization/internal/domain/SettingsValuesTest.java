package com.workix.organization.internal.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SettingsValuesTest {

    @Test
    void anOrganizationWithoutSettingsCountsInSriLankanRupees() {
        assertThat(SettingsValues.defaults().currency()).isEqualTo("LKR");
    }

    @Test
    void anOrganizationMayChooseAnotherCurrency() {
        assertThat(SettingsValues.defaults("Europe/Berlin", "EUR").currency()).isEqualTo("EUR");
    }
}
