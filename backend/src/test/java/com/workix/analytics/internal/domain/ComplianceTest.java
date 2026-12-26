package com.workix.analytics.internal.domain;

import com.workix.workorder.WorkOrderFigures.DueOrder;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ComplianceTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");

    static DueOrder due(int day, String completedAt) {
        return new DueOrder(UUID.randomUUID(), LocalDate.of(2026, 11, day),
                completedAt == null ? null : Instant.parse(completedAt));
    }

    @Test
    void completedByTheDueDateOutOfAllThatWereDue() {
        Compliance compliance = Compliance.of(List.of(
                due(3, "2026-11-01T10:00:00Z"),
                // 23:59 on the due date in Colombo is still on time; one minute later is not.
                due(4, "2026-11-04T18:29:00Z"),
                due(5, "2026-11-05T18:30:00Z"),
                due(6, null)), TODAY, COLOMBO);

        assertThat(compliance).isEqualTo(new Compliance(4, 2));
        assertThat(compliance.percent()).contains(new BigDecimal("50.0"));
    }

    @Test
    void workDueTodayCanStillMakeIt() {
        assertThat(Compliance.of(List.of(due(10, null)), TODAY, COLOMBO).percent()).isEmpty();
        assertThat(Compliance.of(List.of(due(10, null), due(10, "2026-11-10T04:00:00Z")), TODAY, COLOMBO))
                .isEqualTo(new Compliance(1, 1));
    }

    @Test
    void nothingDueIsNotAHundredPercent() {
        assertThat(Compliance.of(List.of(), TODAY, COLOMBO).percent()).isEmpty();
    }
}
