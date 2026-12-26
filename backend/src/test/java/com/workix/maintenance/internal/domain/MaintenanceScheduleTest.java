package com.workix.maintenance.internal.domain;

import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A schedule's cycle (US-08.1, US-08.2): its work order, the next due date on closing, and its checklist. */
class MaintenanceScheduleTest {

    static final LocalDate DUE = LocalDate.of(2026, 11, 10);

    MaintenanceSchedule schedule;

    static SchedulePlan plan(DueBasis basis, List<String> tasks) {
        return new SchedulePlan(" Lubricate bearings ", "  ", 30, IntervalUnit.DAYS, basis, DUE, null, 7, 2, false, tasks);
    }

    @BeforeEach
    void newSchedule() {
        schedule = new MaintenanceSchedule(UUID.randomUUID(), plan(null, List.of(" Grease ", "", "Check play")),
                UUID.randomUUID());
    }

    @Test
    void aNewScheduleIsActiveFloatingAndKeepsItsChecklistInOrder() {
        assertThat(schedule.isActive()).isTrue();
        assertThat(schedule.getDueBasis()).isEqualTo(DueBasis.FLOATING);
        assertThat(schedule.getTitle()).isEqualTo("Lubricate bearings");
        assertThat(schedule.getMaintenanceInstructions()).isNull();
        assertThat(schedule.taskDescriptions()).containsExactly("Grease", "Check play");
        assertThat(schedule.workOrderDate()).isEqualTo(LocalDate.of(2026, 11, 3));
    }

    @Test
    void closingTheCurrentWorkOrderSetsTheNextDueDateOnce() {
        UUID order = UUID.randomUUID();
        schedule.workOrderCreated(order);

        assertThat(schedule.completed(order, LocalDate.of(2026, 11, 12))).isTrue();
        assertThat(schedule.getNextDueDate()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(schedule.getLastCompletedOn()).isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(schedule.getCurrentWorkOrderId()).isNull();

        // The same closing announced again changes nothing.
        assertThat(schedule.completed(order, LocalDate.of(2026, 11, 12))).isFalse();
        assertThat(schedule.getNextDueDate()).isEqualTo(LocalDate.of(2026, 12, 12));
    }

    @Test
    void aFixedScheduleKeepsItsCalendar() {
        schedule.change(plan(DueBasis.FIXED, List.of()));
        UUID order = UUID.randomUUID();
        schedule.workOrderCreated(order);

        schedule.completed(order, LocalDate.of(2026, 11, 25));

        assertThat(schedule.getNextDueDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(schedule.getTasks()).isEmpty();
    }

    @Test
    void theClosingOfAnotherOrderChangesNothing() {
        schedule.workOrderCreated(UUID.randomUUID());

        assertThat(schedule.completed(UUID.randomUUID(), LocalDate.of(2026, 11, 12))).isFalse();
        assertThat(schedule.getNextDueDate()).isEqualTo(DUE);
    }

    @Test
    void overdueAfterTheGracePeriod() {
        assertThat(schedule.isOverdue(LocalDate.of(2026, 11, 12))).isFalse();
        assertThat(schedule.isOverdue(LocalDate.of(2026, 11, 13))).isTrue();
    }

    @Test
    void aPlanIsChecked() {
        assertThatThrownBy(() -> new SchedulePlan(" ", null, 1, IntervalUnit.DAYS, null, DUE, null, 7, 0, false, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SchedulePlan("PM", null, 0, IntervalUnit.DAYS, null, DUE, null, 7, 0, false, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SchedulePlan("PM", null, 1, IntervalUnit.DAYS, null, DUE, null, 366, 0, false, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
