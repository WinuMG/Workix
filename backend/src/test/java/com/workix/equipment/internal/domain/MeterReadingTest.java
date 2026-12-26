package com.workix.equipment.internal.domain;

import com.workix.equipment.EquipmentErrorCode;
import com.workix.shared.error.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules for the next meter reading (US-04.3, FR-02a). */
class MeterReadingTest {

    static final Instant MONDAY = Instant.parse("2026-11-02T08:00:00Z");
    static final Instant TUESDAY = Instant.parse("2026-11-03T08:00:00Z");
    static final MeterReading FIRST = MeterReading.first(UUID.randomUUID(), MONDAY, new BigDecimal("1000.0"), " ",
            UUID.randomUUID());

    static MeterReading next(String reading, Instant at, boolean replaced) {
        return MeterReading.after(FIRST, at, new BigDecimal(reading), replaced, "Night shift", UUID.randomUUID());
    }

    static void assertRefused(EquipmentErrorCode code, Runnable reading) {
        assertThatThrownBy(reading::run).isInstanceOfSatisfying(BusinessRuleException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    @Test
    void theFirstReadingStartsTheRunningHours() {
        assertThat(FIRST.getRunningHours()).isEqualByComparingTo("1000");
        assertThat(FIRST.isMeterReplaced()).isFalse();
        assertThat(FIRST.getNote()).isNull();
    }

    @Test
    void aHigherReadingAddsTheDifference() {
        MeterReading next = next("1016.5", TUESDAY, false);

        assertThat(next.getEquipmentId()).isEqualTo(FIRST.getEquipmentId());
        assertThat(next.getRunningHours()).isEqualByComparingTo("1016.5");
        assertThat(next.getNote()).isEqualTo("Night shift");
    }

    @Test
    void theSameReadingIsAllowedBecauseTheMachineStoodStill() {
        assertThat(next("1000.0", TUESDAY, false).getRunningHours()).isEqualByComparingTo("1000");
    }

    @Test
    void aReadingLowerThanThePreviousOneIsRefused() {
        assertRefused(EquipmentErrorCode.METER_READING_TOO_LOW, () -> next("999.9", TUESDAY, false));
    }

    @Test
    void aReplacedMeterMayStartLowerAndTheRunningHoursCarryOn() {
        MeterReading replaced = next("5.0", TUESDAY, true);
        MeterReading after = MeterReading.after(replaced, TUESDAY.plusSeconds(86_400), new BigDecimal("21.0"), false,
                null, null);

        assertThat(replaced.isMeterReplaced()).isTrue();
        assertThat(replaced.getRunningHours()).isEqualByComparingTo("1000");
        assertThat(after.getRunningHours()).isEqualByComparingTo("1016");
    }

    @Test
    void readingsAreRecordedInOrder() {
        assertRefused(EquipmentErrorCode.METER_READING_NOT_AFTER_PREVIOUS, () -> next("1001.0", MONDAY, false));
        assertRefused(EquipmentErrorCode.METER_READING_NOT_AFTER_PREVIOUS,
                () -> next("1.0", MONDAY.minusSeconds(1), true));
    }
}
