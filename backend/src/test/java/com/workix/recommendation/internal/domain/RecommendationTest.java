package com.workix.recommendation.internal.domain;

import com.workix.equipment.Criticality;
import com.workix.recommendation.RecommendationErrorCode;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.workorder.WorkOrderPriority;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The lifecycle and the priority of a recommendation (FR-10, US-13.2). */
class RecommendationTest {

    static final Instant NOW = Instant.parse("2026-11-02T08:00:00Z");
    static final UUID MANAGER = UUID.randomUUID();

    static Finding finding(long days) {
        return new Finding(WorkOrderPriority.HIGH, "Lubricate bearings is " + days + " days overdue.",
                new Evidence(List.of(Metric.of("Longest overdue", days, "days")), List.of(), List.of()));
    }

    static Recommendation pending() {
        return new Recommendation(1, RecommendationRule.PM_OVERDUE, UUID.randomUUID(), finding(5), NOW);
    }

    static Recommendation inProgress(int orders) {
        Recommendation recommendation = pending();
        recommendation.accept(null, MANAGER, NOW);
        recommendation.startWork(Stream.generate(
                () -> new Work(ActionType.WORK_ORDER, UUID.randomUUID())).limit(orders).toList());
        return recommendation;
    }

    /** Halfway between the rule's severity and the equipment's criticality, rounded up. */
    @ParameterizedTest
    @CsvSource({
            "REPEAT_FAILURE, LOW, MEDIUM", "REPEAT_FAILURE, MEDIUM, HIGH", "REPEAT_FAILURE, HIGH, HIGH",
            "REPEAT_FAILURE, CRITICAL, CRITICAL", "PM_OVERDUE, LOW, MEDIUM", "PM_OVERDUE, MEDIUM, MEDIUM",
            "PM_OVERDUE, HIGH, HIGH", "PM_OVERDUE, CRITICAL, HIGH", "MTBF_DECLINING, CRITICAL, HIGH",
            "MTTR_INCREASING, LOW, MEDIUM", "REPEATED_CORRECTIVE, HIGH, HIGH",
            "HIGH_DOWNTIME_COST, CRITICAL, CRITICAL"})
    void thePriorityComesFromTheRuleAndTheEquipment(RecommendationRule rule, Criticality criticality,
            WorkOrderPriority expected) {
        assertThat(Finding.priority(rule, criticality)).isEqualTo(expected);
    }

    @Test
    void theEvidenceFollowsTheProblemUntilSomeoneDecides() {
        Recommendation recommendation = pending();
        assertThat(recommendation.update(finding(5), NOW.plusSeconds(60))).as("nothing changed").isFalse();
        assertThat(recommendation.getEvidenceUpdatedAt()).isEqualTo(NOW);

        assertThat(recommendation.update(finding(6), NOW.plusSeconds(60))).isTrue();
        assertThat(recommendation.getSummary()).contains("6 days");
        assertThat(recommendation.getGeneratedAt()).isEqualTo(NOW);

        recommendation.accept("This weekend", MANAGER, NOW);
        assertThat(recommendation.update(finding(7), NOW.plusSeconds(90))).isFalse();
        assertThat(recommendation.getSummary()).contains("6 days");
    }

    /** Numbers read back from the database can be written differently. */
    @Test
    void equalNumbersAreTheSameEvidence() {
        assertThat(new Metric("Available", new BigDecimal("100.000"), "EA"))
                .isEqualTo(new Metric("Available", new BigDecimal("1E+2"), "EA"));
        assertThat(new Metric("Available", new BigDecimal("1E+2"), "EA").value().toPlainString()).isEqualTo("100");
    }

    @Test
    void rejectingNeedsAReason() {
        Recommendation recommendation = pending();
        assertThatThrownBy(() -> recommendation.reject("  ", MANAGER, NOW))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(RecommendationErrorCode.REASON_REQUIRED));
        assertThat(recommendation.getStatus()).isEqualTo(RecommendationStatus.PENDING_REVIEW);

        recommendation.reject(" Machine is replaced next week ", MANAGER, NOW);
        assertThat(recommendation.getStatus()).isEqualTo(RecommendationStatus.REJECTED);
        assertThat(recommendation.getReviewNote()).isEqualTo("Machine is replaced next week");
        assertThat(recommendation.getReviewedBy()).isEqualTo(MANAGER);
    }

    @Test
    void aDecisionIsMadeOnce() {
        Recommendation recommendation = pending();
        recommendation.accept(null, MANAGER, NOW);
        assertThatThrownBy(() -> recommendation.reject("No", MANAGER, NOW))
                .isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> recommendation.accept(null, MANAGER, NOW))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void itIsCompletedWhenAllOfItsWorkIsFinished() {
        Recommendation recommendation = inProgress(2);
        assertThat(recommendation.getStatus()).isEqualTo(RecommendationStatus.IN_PROGRESS);

        recommendation.workFinished(recommendation.getActions().getFirst(), ActionStatus.DONE, NOW);
        assertThat(recommendation.closeWhenWorkIsFinished(NOW)).isFalse();

        recommendation.workFinished(recommendation.getActions().getLast(), ActionStatus.CANCELLED, NOW);
        assertThat(recommendation.closeWhenWorkIsFinished(NOW)).isTrue();
        assertThat(recommendation.getStatus()).isEqualTo(RecommendationStatus.COMPLETED);
        assertThat(recommendation.getClosedAt()).isEqualTo(NOW);
    }

    @Test
    void itExpiresWhenAllOfItsWorkWasCancelled() {
        Recommendation recommendation = inProgress(1);
        recommendation.workFinished(recommendation.getActions().getFirst(), ActionStatus.CANCELLED, NOW);
        assertThat(recommendation.closeWhenWorkIsFinished(NOW)).isTrue();
        assertThat(recommendation.getStatus()).isEqualTo(RecommendationStatus.EXPIRED);
        assertThat(recommendation.getClosingNote()).contains("cancelled");
    }

    @Test
    void aProblemThatIsGoneExpiresOnlyWhatNobodyDecided() {
        Recommendation undecided = pending();
        assertThat(undecided.conditionCleared(NOW)).isTrue();
        assertThat(undecided.getStatus()).isEqualTo(RecommendationStatus.EXPIRED);

        Recommendation acknowledged = pending();
        acknowledged.accept(null, MANAGER, NOW);
        assertThat(acknowledged.conditionCleared(NOW)).isTrue();
        assertThat(acknowledged.getStatus()).isEqualTo(RecommendationStatus.COMPLETED);

        Recommendation working = inProgress(1);
        assertThat(working.conditionCleared(NOW)).isFalse();
        assertThat(working.getStatus()).isEqualTo(RecommendationStatus.IN_PROGRESS);
    }

    /** The part is back, whichever way it came; the request itself is followed by whoever orders. */
    @Test
    void oneThatOnlyWaitsForAPurchaseIsCompletedWhenTheProblemIsGone() {
        Recommendation ordered = pending();
        ordered.accept(null, MANAGER, NOW);
        ordered.startWork(List.of(new Work(ActionType.PURCHASE_REQUEST, UUID.randomUUID())));

        assertThat(ordered.conditionCleared(NOW)).isTrue();
        assertThat(ordered.getStatus()).isEqualTo(RecommendationStatus.COMPLETED);
        assertThat(ordered.getActions().getFirst().getStatus()).isEqualTo(ActionStatus.DONE);
    }

    @Test
    void itsEffectIsReviewedOnceAfterItWasCompleted() {
        Recommendation recommendation = inProgress(1);
        assertThatThrownBy(recommendation::effectivenessReviewed).isInstanceOf(InvalidStateTransitionException.class);

        recommendation.workFinished(recommendation.getActions().getFirst(), ActionStatus.DONE, NOW);
        recommendation.closeWhenWorkIsFinished(NOW);
        recommendation.effectivenessReviewed();
        assertThat(recommendation.getStatus()).isEqualTo(RecommendationStatus.EFFECTIVENESS_REVIEWED);
        assertThatThrownBy(recommendation::effectivenessReviewed).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void aRejectedOneKeepsTheRuleQuietUntilTheProblemWasGoneOrTheTimeIsUp() {
        Duration month = Duration.ofDays(30);
        Recommendation rejected = pending();
        assertThat(rejected.keepsQuiet(month, NOW)).isFalse();

        rejected.reject("Known", MANAGER, NOW);
        assertThat(rejected.keepsQuiet(month, NOW.plus(Duration.ofDays(29)))).isTrue();
        assertThat(rejected.keepsQuiet(month, NOW.plus(month))).isFalse();

        assertThat(rejected.conditionCleared(NOW.plusSeconds(60))).isFalse();
        assertThat(rejected.getStatus()).isEqualTo(RecommendationStatus.REJECTED);
        assertThat(rejected.keepsQuiet(month, NOW.plusSeconds(120))).isFalse();
    }
}
