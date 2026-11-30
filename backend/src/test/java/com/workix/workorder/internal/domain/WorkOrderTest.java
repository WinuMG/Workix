package com.workix.workorder.internal.domain;

import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.workorder.WorkOrderErrorCode;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderSource;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** The rules of the work order aggregate (US-05.1, FR-04). */
class WorkOrderTest {

    static final Instant NOW = Instant.parse("2026-11-02T08:00:00Z");

    UUID manager;
    UUID ravi;
    UUID nimal;
    UUID kamal;

    @BeforeEach
    void people() {
        manager = UUID.randomUUID();
        ravi = UUID.randomUUID();
        nimal = UUID.randomUUID();
        kamal = UUID.randomUUID();
    }

    static WorkOrderPlan plan(String... tasks) {
        return new WorkOrderPlan(" Replace bearing ", " ", "Lock out the press first.", WorkOrderPriority.HIGH,
                LocalDate.of(2026, 11, 5), null, Arrays.asList(tasks));
    }

    WorkOrder manual(String... tasks) {
        return new WorkOrder(7, WorkOrderType.CORRECTIVE, WorkOrderSource.MANUAL, null, null, UUID.randomUUID(),
                plan(tasks), manager);
    }

    WorkOrder assigned(UUID lead, UUID... helpers) {
        WorkOrder order = manual();
        order.assign(lead, List.of(helpers), null, manager, NOW);
        return order;
    }

    @Nested
    class Creating {

        @Test
        void startsOpenWithItsPlanAndACreatedEntry() {
            WorkOrder order = manual("Isolate power", "  ", "Replace bearing");

            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.OPEN);
            assertThat(order.getTitle()).isEqualTo("Replace bearing");
            assertThat(order.getDescription()).isNull();
            assertThat(order.getMaintenanceInstructions()).isEqualTo("Lock out the press first.");
            assertThat(order.getLeadTechnicianId()).isNull();
            assertThat(order.getTasks()).extracting(WorkOrderTask::getDescription)
                    .containsExactly("Isolate power", "Replace bearing");
            assertThat(order.getTasks()).extracting(WorkOrderTask::getPosition).containsExactly(0, 1);
            assertThat(order.getHistory()).singleElement().satisfies(entry -> {
                assertThat(entry.getSequence()).isEqualTo(1);
                assertThat(entry.getAction()).isEqualTo(HistoryAction.CREATED);
                assertThat(entry.getFromStatus()).isNull();
                assertThat(entry.getToStatus()).isEqualTo(WorkOrderStatus.OPEN);
                assertThat(entry.getChangedBy()).isEqualTo(manager);
            });
        }

        @Test
        void sourceTypeAndReferenceMustAgree() {
            UUID equipment = UUID.randomUUID();
            UUID report = UUID.randomUUID();
            UUID schedule = UUID.randomUUID();

            assertThatThrownBy(() -> new WorkOrder(1, WorkOrderType.CORRECTIVE, WorkOrderSource.BREAKDOWN, null, null,
                    equipment, plan(), null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new WorkOrder(1, WorkOrderType.PREVENTIVE, WorkOrderSource.BREAKDOWN, report,
                    null, equipment, plan(), null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new WorkOrder(1, WorkOrderType.CORRECTIVE, WorkOrderSource.SCHEDULE, null,
                    schedule, equipment, plan(), null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new WorkOrder(1, WorkOrderType.CORRECTIVE, WorkOrderSource.MANUAL, report, null,
                    equipment, plan(), null)).isInstanceOf(IllegalArgumentException.class);

            assertThat(new WorkOrder(1, WorkOrderType.CORRECTIVE, WorkOrderSource.BREAKDOWN, report, null, equipment,
                    plan(), null).getFailureReportId()).isEqualTo(report);
            assertThat(new WorkOrder(1, WorkOrderType.PREVENTIVE, WorkOrderSource.SCHEDULE, null, schedule,
                    equipment, plan(), null).getScheduleId()).isEqualTo(schedule);
        }

        @Test
        void aTitleIsRequired() {
            assertThatThrownBy(() -> new WorkOrderPlan("  ", null, null, WorkOrderPriority.LOW, null, null, null))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        void numbersAreShownWithSixDigits() {
            assertThat(WorkOrder.formatNumber(42)).isEqualTo("WO-000042");
            assertThat(WorkOrder.formatNumber(1_234_567)).isEqualTo("WO-1234567");
        }
    }

    @Nested
    class Assigning {

        @Test
        void firstAssignmentMakesTheOrderAssignedAndNamesEveryone() {
            WorkOrder order = manual();

            AssignmentChange change = order.assign(ravi, List.of(nimal, kamal), "Ravi knows this press", manager, NOW);

            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.ASSIGNED);
            assertThat(order.getLeadTechnicianId()).isEqualTo(ravi);
            assertThat(order.getHelperIds()).containsExactly(nimal, kamal);
            assertThat(change.changed()).isTrue();
            assertThat(change.reassignment()).isFalse();
            assertThat(change.previousStatus()).isEqualTo(WorkOrderStatus.OPEN);
            assertThat(change.newlyAssigned()).containsExactlyInAnyOrder(ravi, nimal, kamal);
            assertThat(order.getHistory()).last().satisfies(entry -> {
                assertThat(entry.getSequence()).isEqualTo(2);
                assertThat(entry.getAction()).isEqualTo(HistoryAction.ASSIGNED);
                assertThat(entry.getFromStatus()).isEqualTo(WorkOrderStatus.OPEN);
                assertThat(entry.getToStatus()).isEqualTo(WorkOrderStatus.ASSIGNED);
                assertThat(entry.getLeadTechnicianId()).isEqualTo(ravi);
                assertThat(entry.getHelperIds()).containsExactly(nimal, kamal);
                assertThat(entry.getReason()).isEqualTo("Ravi knows this press");
            });
        }

        @Test
        void theLeadCannotAlsoBeAHelper() {
            WorkOrder order = manual();

            assertThatThrownBy(() -> order.assign(ravi, List.of(nimal, ravi), null, manager, NOW))
                    .isInstanceOfSatisfying(BusinessRuleException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(WorkOrderErrorCode.LEAD_ALSO_HELPER));
            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.OPEN);
            assertThat(order.getAssignments()).isEmpty();
        }

        @Test
        void theSameTechniciansAgainChangeNothing() {
            WorkOrder order = assigned(ravi, nimal);

            AssignmentChange change = order.assign(ravi, List.of(nimal), "again", manager, NOW);

            assertThat(change.changed()).isFalse();
            assertThat(order.getHistory()).hasSize(2);
            assertThat(order.getAssignments()).hasSize(2).allMatch(WorkOrderAssignment::isActive);
        }

        @Test
        void reassigningTheLeadReleasesTheOldLeadAndKeepsTheStatus() {
            WorkOrder order = assigned(ravi, nimal);

            AssignmentChange change = order.assign(kamal, List.of(nimal), "Ravi is on leave", manager, NOW);

            assertThat(order.getStatus()).isEqualTo(WorkOrderStatus.ASSIGNED);
            assertThat(order.getLeadTechnicianId()).isEqualTo(kamal);
            assertThat(order.getHelperIds()).containsExactly(nimal);
            assertThat(change.reassignment()).isTrue();
            assertThat(change.previousLeadTechnicianId()).isEqualTo(ravi);
            assertThat(change.newlyAssigned()).containsExactly(kamal);
            assertThat(order.getAssignments()).filteredOn(a -> a.getTechnicianId().equals(ravi)).singleElement()
                    .satisfies(old -> {
                        assertThat(old.isActive()).isFalse();
                        assertThat(old.getReleasedAt()).isEqualTo(NOW);
                        assertThat(old.getReleasedBy()).isEqualTo(manager);
                    });
            assertThat(order.getHistory()).last().satisfies(entry -> {
                assertThat(entry.getAction()).isEqualTo(HistoryAction.REASSIGNED);
                assertThat(entry.getFromStatus()).isEqualTo(WorkOrderStatus.ASSIGNED);
                assertThat(entry.getToStatus()).isEqualTo(WorkOrderStatus.ASSIGNED);
                assertThat(entry.getLeadTechnicianId()).isEqualTo(kamal);
                assertThat(entry.getPreviousLeadTechnicianId()).isEqualTo(ravi);
                assertThat(entry.getReason()).isEqualTo("Ravi is on leave");
            });
        }

        @Test
        void promotingAHelperNotifiesThemAsTheNewLead() {
            WorkOrder order = assigned(ravi, nimal);

            AssignmentChange change = order.assign(nimal, List.of(ravi), null, manager, NOW);

            assertThat(order.getLeadTechnicianId()).isEqualTo(nimal);
            assertThat(order.getHelperIds()).containsExactly(ravi);
            assertThat(change.newlyAssigned()).containsExactly(nimal);
            assertThat(order.getAssignments()).filteredOn(WorkOrderAssignment::isActive)
                    .extracting(WorkOrderAssignment::getTechnicianId, WorkOrderAssignment::getRole)
                    .containsExactlyInAnyOrder(
                            tuple(nimal, AssignmentRole.LEAD),
                            tuple(ravi, AssignmentRole.HELPER));
        }

        @Test
        void changingOnlyTheHelpersKeepsTheLeadAndNotifiesOnlyNewHelpers() {
            WorkOrder order = assigned(ravi, nimal);

            AssignmentChange change = order.assign(ravi, List.of(kamal), null, manager, NOW);

            assertThat(change.previousLeadTechnicianId()).isNull();
            assertThat(change.helperIds()).containsExactly(kamal);
            assertThat(change.newlyAssigned()).containsExactly(kamal);
            assertThat(order.getHelperIds()).containsExactly(kamal);
            assertThat(order.getHistory()).last().satisfies(entry -> {
                assertThat(entry.getPreviousLeadTechnicianId()).isNull();
                assertThat(entry.getHelperIds()).containsExactly(kamal);
            });
        }

        @Test
        void removingEveryHelperIsAReassignment() {
            WorkOrder order = assigned(ravi, nimal);

            AssignmentChange change = order.assign(ravi, List.of(), null, manager, NOW);

            assertThat(change.changed()).isTrue();
            assertThat(change.newlyAssigned()).isEmpty();
            assertThat(order.getHelperIds()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(value = WorkOrderStatus.class, names = {"IN_PROGRESS", "ON_HOLD"})
        void workThatHasStartedCanBeReassigned(WorkOrderStatus status) {
            WorkOrder order = assigned(ravi);
            ReflectionTestUtils.setField(order, "status", status);

            order.assign(kamal, List.of(), null, manager, NOW);

            assertThat(order.getStatus()).isEqualTo(status);
            assertThat(order.getLeadTechnicianId()).isEqualTo(kamal);
        }

        @ParameterizedTest
        @EnumSource(value = WorkOrderStatus.class, names = {"COMPLETED", "CLOSED", "CANCELLED"})
        void finishedWorkCannotBeAssigned(WorkOrderStatus status) {
            WorkOrder order = assigned(ravi);
            ReflectionTestUtils.setField(order, "status", status);

            assertThatThrownBy(() -> order.assign(kamal, List.of(), null, manager, NOW))
                    .isInstanceOf(InvalidStateTransitionException.class)
                    .hasMessageContaining("WO-000007");
            assertThat(order.getLeadTechnicianId()).isEqualTo(ravi);
        }
    }

    @Nested
    class Planning {

        @Test
        void thePlanCanChangeUntilTheWorkStarts() {
            WorkOrder order = manual("Isolate power");
            WorkOrderTask kept = order.getTasks().getFirst();

            order.changePlan(new WorkOrderPlan("Replace both bearings", "Noise", "Use the puller",
                    WorkOrderPriority.CRITICAL, null, null, List.of("Isolate power")));

            assertThat(order.getTitle()).isEqualTo("Replace both bearings");
            assertThat(order.getPriority()).isEqualTo(WorkOrderPriority.CRITICAL);
            assertThat(order.getDueDate()).isNull();
            assertThat(order.getTasks()).singleElement().isSameAs(kept);

            order.assign(ravi, List.of(), null, manager, NOW);
            order.changePlan(plan("Isolate power", "Check alignment"));

            assertThat(order.getTasks()).extracting(WorkOrderTask::getDescription)
                    .containsExactly("Isolate power", "Check alignment");
        }

        @ParameterizedTest
        @EnumSource(value = WorkOrderStatus.class, names = {"IN_PROGRESS", "ON_HOLD", "COMPLETED", "CLOSED",
                "CANCELLED"})
        void thePlanIsFixedOnceTheWorkStarted(WorkOrderStatus status) {
            WorkOrder order = assigned(ravi);
            ReflectionTestUtils.setField(order, "status", status);

            assertThatThrownBy(() -> order.changePlan(plan("Something else")))
                    .isInstanceOf(InvalidStateTransitionException.class);
        }
    }
}
