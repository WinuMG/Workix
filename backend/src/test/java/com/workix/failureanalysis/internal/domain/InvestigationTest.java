package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.CapaActionStatus;
import com.workix.failureanalysis.CapaActionType;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.InvestigationTrigger;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.failureanalysis.internal.domain.CapaAction.Plan;
import com.workix.failureanalysis.internal.domain.FailureReport.Ratings;
import com.workix.failureanalysis.internal.domain.Investigation.Why;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of an investigation (US-10.2, US-10.3) and of its actions (US-10.4), without the database. */
class InvestigationTest {

    static final Instant NOW = Instant.parse("2026-11-02T08:00:00Z");
    static final LocalDate DUE = LocalDate.parse("2026-11-16");

    final UUID manager = UUID.randomUUID();
    final UUID technician = UUID.randomUUID();

    static FailureReport report() {
        FailureReport report = new FailureReport(1, UUID.randomUUID(), null, NOW, "Leak", false,
                FailureCategory.HYDRAULIC, new Ratings(4, 2, 1), UUID.randomUUID());
        ReflectionTestUtils.setField(report, "id", UUID.randomUUID());
        return report;
    }

    static Investigation investigation(InvestigationTrigger trigger) {
        return new Investigation(1, report(), trigger, DUE, null);
    }

    @Test
    void itStartsOpenAndCoversItsFailure() {
        FailureReport report = report();
        Investigation investigation = new Investigation(7, report, InvestigationTrigger.SEVERITY, DUE, null);

        assertThat(investigation.getStatus()).isEqualTo(InvestigationStatus.OPEN);
        assertThat(investigation.coveredReportIds()).containsExactly(report.getId());
        assertThat(investigation.getCategory()).isEqualTo(FailureCategory.HYDRAULIC);
        assertThat(Investigation.formatNumber(7)).isEqualTo("INV-000007");

        investigation.cover(report.getId());
        assertThat(investigation.coveredReportIds()).hasSize(1);
    }

    /** Opened by accepting a recommendation (US-13.3): about the machine, not about a breakdown. */
    @Test
    void oneFromARecommendationCoversNoFailureAndCanBeCancelled() {
        UUID press = UUID.randomUUID();
        UUID recommendation = UUID.randomUUID();
        Investigation investigation = Investigation.forRecommendation(8, press, "Repairs take longer than before",
                recommendation, DUE, manager);

        assertThat(investigation.getTrigger()).isEqualTo(InvestigationTrigger.RECOMMENDATION);
        assertThat(investigation.getSubject()).isEqualTo("Repairs take longer than before");
        assertThat(investigation.getRecommendationId()).isEqualTo(recommendation);
        assertThat(investigation.getCategory()).isNull();
        assertThat(investigation.coveredReportIds()).isEmpty();
        assertThatThrownBy(() -> Investigation.forRecommendation(9, press, " ", recommendation, DUE, manager))
                .isInstanceOf(IllegalArgumentException.class);

        investigation.cancel("Not worth it", manager, NOW);
        assertThat(investigation.getStatus()).isEqualTo(InvestigationStatus.CANCELLED);
    }

    @Test
    void assigningOrWorkingOnItPutsItInProgress() {
        Investigation investigation = investigation(InvestigationTrigger.SEVERITY);
        investigation.assign(technician, DUE.plusDays(3), NOW);

        assertThat(investigation.getStatus()).isEqualTo(InvestigationStatus.IN_PROGRESS);
        assertThat(investigation.isInvestigator(technician)).isTrue();
        assertThat(investigation.getDueDate()).isEqualTo(DUE.plusDays(3));

        Investigation other = investigation(InvestigationTrigger.SEVERITY);
        other.addFinding(manager, " Oil on the floor ");
        assertThat(other.getStatus()).isEqualTo(InvestigationStatus.IN_PROGRESS);
        assertThat(other.getFindings().getFirst().getText()).isEqualTo("Oil on the floor");
    }

    @Test
    void theFiveWhysKeepTheirOrderAndAtMostOneRootCause() {
        Investigation investigation = investigation(InvestigationTrigger.SEVERITY);
        investigation.replaceWhys(List.of(new Why("Why stopped?", "Overheated"), new Why("Why hot?", "Fan broke")), 1);

        assertThat(investigation.getWhys()).extracting(InvestigationWhy::getPosition).containsExactly(1, 2);
        assertThat(investigation.rootCause()).get().extracting(InvestigationWhy::getAnswer).isEqualTo("Fan broke");

        investigation.replaceWhys(List.of(new Why("Why?", "Draft")), null);
        assertThat(investigation.rootCause()).isEmpty();
        assertThat(investigation.getWhys()).hasSize(1);
    }

    @Test
    void invalidChainsChangeNothing() {
        Investigation investigation = investigation(InvestigationTrigger.SEVERITY);
        investigation.replaceWhys(List.of(new Why("Why?", "Kept")), 0);

        assertThatThrownBy(() -> investigation.replaceWhys(List.of(), null))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> investigation.replaceWhys(List.of(new Why("Why?", "A")), 1))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> investigation.replaceWhys(List.of(new Why("Why?", "A"), new Why(" ", "B")), 0))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> investigation.replaceWhys(
                List.of(new Why("1", "1"), new Why("2", "2"), new Why("3", "3"), new Why("4", "4"),
                        new Why("5", "5"), new Why("6", "6"), new Why("7", "7"), new Why("8", "8")), null))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(investigation.getWhys()).extracting(InvestigationWhy::getAnswer).containsExactly("Kept");
    }

    @Test
    void completingNeedsTheRootCauseItsCategoryAndDoneActions() {
        Investigation investigation = investigation(InvestigationTrigger.SEVERITY);
        assertThatThrownBy(() -> investigation.complete(RootCauseCategory.MACHINE, null, 1, true, manager, NOW))
                .hasMessageContaining("root cause");
        investigation.replaceWhys(List.of(new Why("Why?", "Worn seal")), 0);
        assertThatThrownBy(() -> investigation.complete(null, null, 1, true, manager, NOW))
                .hasMessageContaining("category");
        assertThatThrownBy(() -> investigation.complete(RootCauseCategory.MACHINE, null, 0, true, manager, NOW))
                .hasMessageContaining("at least one");
        assertThatThrownBy(() -> investigation.complete(RootCauseCategory.MACHINE, null, 2, false, manager, NOW))
                .hasMessageContaining("must be done");

        investigation.complete(RootCauseCategory.MACHINE, " ", 2, true, manager, NOW);

        assertThat(investigation.getStatus()).isEqualTo(InvestigationStatus.COMPLETED);
        assertThat(investigation.getRootCauseSummary()).isEqualTo("Worn seal");
        // Completed without an investigator: whoever completed it was the investigator.
        assertThat(investigation.getInvestigatorId()).isEqualTo(manager);
        assertThatThrownBy(() -> investigation.addFinding(manager, "Late"))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void onlyACompletedInvestigationIsReopened() {
        Investigation investigation = investigation(InvestigationTrigger.SEVERITY);
        assertThatThrownBy(investigation::reopen).isInstanceOf(InvalidStateTransitionException.class);
        investigation.replaceWhys(List.of(new Why("Why?", "Worn seal")), 0);
        investigation.complete(RootCauseCategory.MACHINE, "Seal worn out", 1, true, manager, NOW);

        investigation.reopen();

        assertThat(investigation.getStatus()).isEqualTo(InvestigationStatus.IN_PROGRESS);
        assertThat(investigation.getCompletedAt()).isNull();
        assertThat(investigation.getReopenedCount()).isOne();
    }

    @Test
    void onlyManualInvestigationsAreCancelledAndOnlySeverityOnesWithdrawn() {
        assertThatThrownBy(() -> investigation(InvestigationTrigger.REPEAT_FAILURE).cancel("No", manager, NOW))
                .isInstanceOf(BusinessRuleException.class);
        Investigation manual = investigation(InvestigationTrigger.MANUAL);
        assertThatThrownBy(() -> manual.cancel(" ", manager, NOW)).isInstanceOf(BusinessRuleException.class);
        manual.cancel("Wrong report", manager, NOW);
        assertThat(manual.getStatus()).isEqualTo(InvestigationStatus.CANCELLED);
        assertThat(manual.coveredReportIds()).isEmpty();

        assertThat(investigation(InvestigationTrigger.REPEAT_FAILURE).withdrawAsNotRequired(manager, NOW)).isFalse();
        Investigation severe = investigation(InvestigationTrigger.SEVERITY);
        assertThat(severe.withdrawAsNotRequired(manager, NOW)).isTrue();
        assertThat(severe.getStatus()).isEqualTo(InvestigationStatus.CANCELLED);
        Investigation shared = investigation(InvestigationTrigger.SEVERITY);
        shared.cover(UUID.randomUUID());
        assertThat(shared.withdrawAsNotRequired(manager, NOW)).isFalse();
    }

    @Test
    void anInvestigationIsOverdueAfterItsDueDateUntilDone() {
        Investigation investigation = investigation(InvestigationTrigger.SEVERITY);
        assertThat(investigation.isOverdue(DUE)).isFalse();
        assertThat(investigation.isOverdue(DUE.plusDays(1))).isTrue();
        investigation.replaceWhys(List.of(new Why("Why?", "Worn seal")), 0);
        investigation.complete(RootCauseCategory.MACHINE, null, 1, true, manager, NOW);
        assertThat(investigation.isOverdue(DUE.plusDays(1))).isFalse();
    }

    @Test
    void anActionMovesOpenInProgressDoneVerifiedAndBackWhenItDidNotWork() {
        CapaAction action = new CapaAction(UUID.randomUUID(),
                new Plan(CapaActionType.CORRECTIVE, " Replace the seal ", technician, DUE), manager);
        assertThat(action.getDescription()).isEqualTo("Replace the seal");
        assertThatThrownBy(() -> action.verify(true, null, manager, NOW))
                .isInstanceOf(InvalidStateTransitionException.class);

        action.start(NOW);
        action.done("Fitted", technician, NOW);
        assertThat(action.getStatus()).isEqualTo(CapaActionStatus.DONE);
        assertThat(action.getStatus().isDone()).isTrue();

        action.verify(false, "Leaks again", manager, NOW);
        assertThat(action.getStatus()).isEqualTo(CapaActionStatus.OPEN);
        assertThat(action.getDoneAt()).isNull();
        assertThat(action.getIneffectiveCount()).isOne();

        action.done(null, technician, NOW);
        action.verify(true, "Dry for a week", manager, NOW);
        assertThat(action.getStatus()).isEqualTo(CapaActionStatus.VERIFIED);
        assertThatThrownBy(() -> action.replan(new Plan(CapaActionType.PREVENTIVE, "Other", manager, DUE)))
                .isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> action.start(NOW)).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void anActionIsOverdueUntilItIsDone() {
        CapaAction action = new CapaAction(UUID.randomUUID(),
                new Plan(CapaActionType.PREVENTIVE, "Add a lubrication task", technician, DUE), manager);
        assertThat(action.isOverdue(DUE.plusDays(1))).isTrue();
        action.done(null, technician, NOW);
        assertThat(action.isOverdue(DUE.plusDays(1))).isFalse();
    }
}
