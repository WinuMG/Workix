package com.workix.workorder.internal.domain;

import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.workorder.HoldReason;
import com.workix.workorder.WorkOrderErrorCode;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderSource;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Executing, verifying and cancelling a work order (US-05.2, US-05.3, FR-04). */
class WorkOrderLifecycleTest {

    static final Instant T0 = Instant.parse("2026-11-02T08:00:00Z");
    static final LocalDate TODAY = LocalDate.of(2026, 11, 2);

    UUID manager;
    UUID lead;
    UUID helper;
    WorkOrder order;

    @BeforeEach
    void assignedOrder() {
        manager = UUID.randomUUID();
        lead = UUID.randomUUID();
        helper = UUID.randomUUID();
        order = new WorkOrder(3, WorkOrderType.CORRECTIVE, WorkOrderSource.MANUAL, null, null, UUID.randomUUID(),
                new WorkOrderPlan("Replace seal", null, null, WorkOrderPriority.HIGH, null, 60,
                        List.of("Close valves", "Replace seal")),
                manager);
        order.assign(lead, List.of(helper), null, manager, T0);
        // Tasks get their ids when saved; the tests give them ids by hand.
        order.getTasks().forEach(task -> ReflectionTestUtils.setField(task, "id", UUID.randomUUID()));
    }

    static Instant at(int minutes) {
        return T0.plus(Duration.ofMinutes(minutes));
    }

    void checkEveryTask() {
        order.getTasks().forEach(task -> order.recordTaskResult(task.getId(), TaskResult.DONE, null, lead, at(5)));
    }

    void logHours() {
        WorkOrderLabor entry = order.addLabor(lead, TODAY, new BigDecimal("2.00"), null, lead, TODAY);
        ReflectionTestUtils.setField(entry, "id", UUID.randomUUID());
    }

    @Nested
    class Executing {

        @Test
        void startHoldResumeAndCompleteAddUpTheTimeWorked() {
            order.start(lead, at(0));
            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.IN_PROGRESS);
            assertThat(order.getStartedAt()).isEqualTo(at(0));

            order.hold(HoldReason.WAITING_FOR_PARTS, "Seal kit on order", lead, at(30));
            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.ON_HOLD);
            assertThat(order.getHoldReason()).isEqualTo(HoldReason.WAITING_FOR_PARTS);
            assertThat(order.workedTime(at(500))).isEqualTo(Duration.ofMinutes(30));

            order.resume(lead, at(120));
            assertThat(order.getHoldReason()).isNull();
            checkEveryTask();
            logHours();
            order.complete(" Seal replaced ", "1 seal kit", lead, at(165));

            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.COMPLETED);
            assertThat(order.getCompletedAt()).isEqualTo(at(165));
            assertThat(order.getWorkNotes()).isEqualTo("Seal replaced");
            assertThat(order.getPartsUsed()).isEqualTo("1 seal kit");
            // 30 minutes before the hold and 45 after it; the 90 minutes on hold do not count.
            assertThat(order.workedTime(at(1000))).isEqualTo(Duration.ofMinutes(75));
            assertThat(order.getHistory()).extracting(WorkOrderStatusHistory::getAction).containsExactly(
                    HistoryAction.CREATED, HistoryAction.ASSIGNED, HistoryAction.STARTED, HistoryAction.HELD,
                    HistoryAction.RESUMED, HistoryAction.COMPLETED);
            assertThat(order.getHistory().get(3).getReason()).isEqualTo("Waiting for parts: Seal kit on order");
        }

        @Test
        void anOpenOrderCannotStartAndFinishedWorkCannotBeHeld() {
            WorkOrder open = new WorkOrder(4, WorkOrderType.CORRECTIVE, WorkOrderSource.MANUAL, null, null,
                    UUID.randomUUID(), new WorkOrderPlan("Fix", null, null, WorkOrderPriority.LOW, null, null,
                            List.of()), manager);

            assertThatThrownBy(() -> open.start(manager, T0)).isInstanceOf(InvalidStateTransitionException.class);
            assertThatThrownBy(() -> order.hold(HoldReason.WAITING_FOR_ACCESS, null, lead, T0))
                    .isInstanceOf(InvalidStateTransitionException.class);
            assertThatThrownBy(() -> order.resume(lead, T0)).isInstanceOf(InvalidStateTransitionException.class);
            assertThatThrownBy(() -> order.complete("x", "None", lead, T0))
                    .isInstanceOf(InvalidStateTransitionException.class);
        }

        @Test
        void aHoldForAnOtherReasonNeedsANote() {
            order.start(lead, T0);

            assertThatThrownBy(() -> order.hold(HoldReason.OTHER, "  ", lead, at(1)))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.HOLD_NOTE_REQUIRED));
            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.IN_PROGRESS);
        }

        @Test
        void completingNeedsEveryChecklistResultAndLaborHours() {
            order.start(lead, T0);
            UUID first = order.getTasks().getFirst().getId();
            order.recordTaskResult(first, TaskResult.DONE, null, lead, at(1));

            assertThatThrownBy(() -> order.complete("Done", "None", lead, at(2)))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.CHECKLIST_INCOMPLETE);
                        assertThat(e.getMessage()).isEqualTo("1 of 2 checklist tasks have no result yet.");
                    });

            checkEveryTask();
            assertThatThrownBy(() -> order.complete("Done", "None", lead, at(2)))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.LABOR_MISSING));
            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.IN_PROGRESS);
        }

        @Test
        void aTaskNotDoneNeedsANoteAndOnlyTheOrdersTasksCanBeChecked() {
            order.start(lead, T0);
            WorkOrderTask task = order.getTasks().getFirst();

            assertThatThrownBy(() -> order.recordTaskResult(task.getId(), TaskResult.NOT_DONE, " ", lead, at(1)))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.TASK_NOTE_REQUIRED));
            assertThatThrownBy(() -> order.recordTaskResult(UUID.randomUUID(), TaskResult.DONE, null, lead, at(1)))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.UNKNOWN_TASK));

            order.recordTaskResult(task.getId(), TaskResult.NOT_DONE, "Valve seized", lead, at(1));
            assertThat(task.getResult()).isEqualTo(TaskResult.NOT_DONE);
            assertThat(task.getResultNote()).isEqualTo("Valve seized");
            assertThat(task.getCompletedBy()).isEqualTo(lead);
        }

        @Test
        void checklistResultsAreOnlyRecordedWhileTheWorkIsInProgress() {
            UUID task = order.getTasks().getFirst().getId();

            assertThatThrownBy(() -> order.recordTaskResult(task, TaskResult.DONE, null, lead, T0))
                    .isInstanceOf(InvalidStateTransitionException.class);
        }
    }

    @Nested
    class Labor {

        @Test
        void hoursAreRecordedForPeopleOnTheOrderOnlyAndNeverOverADay() {
            order.start(lead, T0);
            order.addLabor(helper, TODAY, new BigDecimal("20.00"), "Night shift", lead, TODAY);

            assertThatThrownBy(() -> order.addLabor(helper, TODAY, new BigDecimal("4.50"), null, lead, TODAY))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.LABOR_DAY_EXCEEDED));
            assertThatThrownBy(() -> order.addLabor(UUID.randomUUID(), TODAY, BigDecimal.ONE, null, lead, TODAY))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getErrorCode())
                            .isEqualTo(WorkOrderErrorCode.LABOR_TECHNICIAN_NOT_ON_ORDER));
            assertThatThrownBy(() -> order.addLabor(lead, TODAY.plusDays(1), BigDecimal.ONE, null, lead, TODAY))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.LABOR_DATE_IN_FUTURE));
            assertThatThrownBy(() -> order.addLabor(lead, TODAY, BigDecimal.ZERO, null, lead, TODAY))
                    .isInstanceOf(IllegalArgumentException.class);

            order.addLabor(helper, TODAY, new BigDecimal("4.00"), null, lead, TODAY);
            assertThat(order.getLabor()).hasSize(2);
        }

        @Test
        void aTechnicianWhoLeftTheOrderStillGetsTheirHours() {
            order.start(lead, T0);
            order.assign(lead, List.of(), "Helper moved on", manager, at(10));

            order.addLabor(helper, TODAY, new BigDecimal("1.00"), null, lead, TODAY);
            assertThat(order.isOnOrder(helper)).isFalse();
            assertThat(order.wasOnOrder(helper)).isTrue();
        }

        @Test
        void laborIsRecordedWhileTheWorkRunsOrWaitsAndRemovedByItsId() {
            assertThatThrownBy(() -> order.addLabor(lead, TODAY, BigDecimal.ONE, null, lead, TODAY))
                    .isInstanceOf(InvalidStateTransitionException.class);
            order.start(lead, T0);
            order.hold(HoldReason.WAITING_FOR_ACCESS, null, lead, at(5));
            logHours();
            UUID id = order.getLabor().getFirst().getId();

            assertThatThrownBy(() -> order.removeLabor(UUID.randomUUID()))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.UNKNOWN_LABOR));
            order.removeLabor(id);
            assertThat(order.getLabor()).isEmpty();
        }

        @Test
        void notesAreWrittenUntilTheOrderIsClosedOrCancelled() {
            order.addNote(helper, " Smells of burnt oil ");
            assertThat(order.getNotes()).singleElement().satisfies(note -> {
                assertThat(note.getText()).isEqualTo("Smells of burnt oil");
                assertThat(note.getAuthorId()).isEqualTo(helper);
            });

            order.cancel("Duplicate", manager, at(1));
            assertThatThrownBy(() -> order.addNote(helper, "More"))
                    .isInstanceOf(InvalidStateTransitionException.class);
        }
    }

    @Nested
    class Verifying {

        void complete() {
            order.start(lead, at(0));
            checkEveryTask();
            logHours();
            order.complete("Seal replaced", "1 seal kit", lead, at(60));
        }

        @Test
        void verifyingClosesTheOrderAndRecordsWhoAndWhen() {
            complete();

            order.verify(manager, at(90));

            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.CLOSED);
            assertThat(order.getVerifiedBy()).isEqualTo(manager);
            assertThat(order.getVerifiedAt()).isEqualTo(at(90));
            assertThat(order.getClosedAt()).isEqualTo(at(90));
            assertThat(order.getHistory().getLast().getAction()).isEqualTo(HistoryAction.VERIFIED);
        }

        @Test
        void rejectingSendsTheWorkBackForReworkAndTheClockRunsAgain() {
            complete();

            order.reject("Still leaking", manager, at(90));

            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.IN_PROGRESS);
            assertThat(order.getCompletedAt()).isNull();
            assertThat(order.getHistory().getLast().getReason()).isEqualTo("Still leaking");
            assertThat(order.workedTime(at(100))).isEqualTo(Duration.ofMinutes(70));

            order.complete("Seal reseated", "None", lead, at(120));
            assertThat(order.workedTime(at(500))).isEqualTo(Duration.ofMinutes(90));
        }

        @Test
        void onlyCompletedWorkIsVerifiedOrRejected() {
            assertThatThrownBy(() -> order.verify(manager, T0)).isInstanceOf(InvalidStateTransitionException.class);
            assertThatThrownBy(() -> order.reject("No", manager, T0))
                    .isInstanceOf(InvalidStateTransitionException.class);
        }

        @Test
        void openAssignedOrOnHoldOrdersCanBeCancelledWithAReason() {
            order.start(lead, T0);
            order.hold(HoldReason.WAITING_FOR_PRODUCTION_WINDOW, null, lead, at(10));

            order.cancel("Machine replaced", manager, at(20));

            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.CANCELLED);
            assertThat(order.getCancellationReason()).isEqualTo("Machine replaced");
            assertThat(order.getCancelledAt()).isEqualTo(at(20));
            assertThat(order.getHoldReason()).isNull();
            assertThatThrownBy(() -> order.cancel("Again", manager, at(30)))
                    .isInstanceOf(InvalidStateTransitionException.class);
        }

        @Test
        void workInProgressOrCompletedCannotBeCancelled() {
            order.start(lead, T0);

            assertThatThrownBy(() -> order.cancel("Stop", manager, at(1)))
                    .isInstanceOf(InvalidStateTransitionException.class);
        }
    }

    @Nested
    class Priority {

        @Test
        void theCalculatedPriorityIsSetOnUnfinishedOrdersOnly() {
            assertThat(order.applyCalculatedPriority(WorkOrderPriority.CRITICAL, new BigDecimal("4.60"))).isTrue();
            assertThat(order.getPriority()).isEqualTo(WorkOrderPriority.CRITICAL);
            assertThat(order.getPriorityScore()).isEqualByComparingTo("4.60");

            order.cancel("Duplicate", manager, T0);
            assertThat(order.applyCalculatedPriority(WorkOrderPriority.LOW, new BigDecimal("1.20"))).isFalse();
            assertThat(order.getPriority()).isEqualTo(WorkOrderPriority.CRITICAL);
        }

        @Test
        void aCalculatedPriorityCannotBeChangedByEditingThePlan() {
            order.applyCalculatedPriority(WorkOrderPriority.HIGH, new BigDecimal("3.90"));

            assertThatThrownBy(() -> order.changePlan(new WorkOrderPlan("Replace seal", null, null,
                    WorkOrderPriority.LOW, null, null, List.of())))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.PRIORITY_IS_CALCULATED));
            order.changePlan(new WorkOrderPlan("Replace the seal", null, null, WorkOrderPriority.HIGH, null, 30,
                    List.of()));
            assertThat(order.getEstimatedMinutes()).isEqualTo(30);
        }

        @Test
        void anOverrideChangesTheClassAndKeepsTheCalculatedScore() {
            order.applyCalculatedPriority(WorkOrderPriority.MEDIUM, new BigDecimal("2.95"));
            order.start(lead, T0);

            order.overridePriority(WorkOrderPriority.HIGH);

            assertThat(order.getPriority()).isEqualTo(WorkOrderPriority.HIGH);
            assertThat(order.getPriorityScore()).isEqualByComparingTo("2.95");
        }

        @Test
        void aFinishedOrderCannotBeOverridden() {
            order.applyCalculatedPriority(WorkOrderPriority.MEDIUM, new BigDecimal("2.95"));
            order.cancel("Duplicate", manager, T0);

            assertThatThrownBy(() -> order.overridePriority(WorkOrderPriority.HIGH))
                    .isInstanceOf(InvalidStateTransitionException.class);
            assertThat(order.getPriority()).isEqualTo(WorkOrderPriority.MEDIUM);
        }
    }
}
