package com.workix.maintenance.internal.domain;

import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The FR-03 date rules (US-08.1, sub-task 08.1.1). */
class DueDatesTest {

    static final LocalDate DUE = LocalDate.of(2026, 11, 10);

    @ParameterizedTest(name = "{0} every {1} {2}, due {3}, done {4}: next {5}")
    @CsvSource({
            // Floating: from the completion day, so late work moves the schedule.
            "FLOATING, 30, DAYS,   2026-11-10, 2026-11-14, 2026-12-14",
            "FLOATING, 2,  WEEKS,  2026-11-10, 2026-11-08, 2026-11-22",
            "FLOATING, 3,  MONTHS, 2026-11-10, 2026-11-12, 2027-02-12",
            // Fixed: from the previous due date, however late or early the work was.
            "FIXED,    30, DAYS,   2026-11-10, 2026-11-14, 2026-12-10",
            "FIXED,    2,  WEEKS,  2026-11-10, 2026-11-08, 2026-11-24",
            "FIXED,    1,  MONTHS, 2026-11-10, 2026-12-20, 2026-12-10",
            // Months end on the last day of a shorter month.
            "FIXED,    1,  MONTHS, 2027-01-31, 2027-01-31, 2027-02-28",
            "FLOATING, 1,  MONTHS, 2028-01-20, 2028-01-31, 2028-02-29",
            "FIXED,    12, MONTHS, 2028-02-29, 2028-03-01, 2029-02-28",
    })
    void nextDueDate(DueBasis basis, int value, IntervalUnit unit, LocalDate previousDue, LocalDate completedOn,
            LocalDate expected) {
        assertThat(DueDates.next(basis, value, unit, previousDue, completedOn)).isEqualTo(expected);
    }

    @Test
    void theIntervalIsAtLeastOne() {
        assertThatThrownBy(() -> DueDates.next(DueBasis.FIXED, 0, IntervalUnit.DAYS, DUE, DUE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theWorkOrderIsCreatedLeadTimeDaysBeforeTheDueDate() {
        assertThat(DueDates.workOrderDate(DUE, 7)).isEqualTo(LocalDate.of(2026, 11, 3));
        assertThat(DueDates.workOrderDue(DUE, 7, LocalDate.of(2026, 11, 2))).isFalse();
        assertThat(DueDates.workOrderDue(DUE, 7, LocalDate.of(2026, 11, 3))).isTrue();
        assertThat(DueDates.workOrderDue(DUE, 0, LocalDate.of(2026, 11, 9))).isFalse();
        assertThat(DueDates.workOrderDue(DUE, 0, DUE)).isTrue();
        assertThat(DueDates.workOrderDue(DUE, 7, LocalDate.of(2026, 12, 1))).isTrue();
    }

    @Test
    void overdueOnceTheDueDatePlusTheGracePeriodHasPassed() {
        assertThat(DueDates.overdue(DUE, 0, DUE)).isFalse();
        assertThat(DueDates.overdue(DUE, 0, DUE.plusDays(1))).isTrue();
        assertThat(DueDates.overdue(DUE, 3, DUE.plusDays(3))).isFalse();
        assertThat(DueDates.overdue(DUE, 3, DUE.plusDays(4))).isTrue();
    }
}
