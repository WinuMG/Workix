package com.workix.priority.internal;

import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityFactors;
import com.workix.workorder.WorkOrderPriority;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The FR-07 priority formula, bands and safety overrides (US-07.1 core). */
class PriorityCalculatorTest {

    /** The specification's default weights: 20 % C, 25 % S, 20 % I, 25 % R, 10 % U. */
    static final PriorityWeights DEFAULT = weights("0.20", "0.25", "0.20", "0.25", "0.10");

    static PriorityWeights weights(String c, String s, String i, String r, String u) {
        return new PriorityWeights(new BigDecimal(c), new BigDecimal(s), new BigDecimal(i), new BigDecimal(r),
                new BigDecimal(u));
    }

    static PriorityCalculation calculate(int c, int s, int i, int r, int u) {
        return PriorityCalculator.calculate(new PriorityFactors(c, s, i, r, u), DEFAULT, "PRI-1.0");
    }

    @Nested
    class WorkedExamples {

        @Test
        void criticalPressStoppedWithModerateSafetyRiskIsHigh() {
            PriorityCalculation result = calculate(5, 4, 4, 3, 5);

            assertThat(result.score()).isEqualByComparingTo("4.05");
            assertThat(result.priority()).isEqualTo(WorkOrderPriority.HIGH);
            assertThat(result.raisedBySafety()).isFalse();
            assertThat(result.algorithmVersion()).isEqualTo("PRI-1.0");
            assertThat(result.contributions().criticality()).isEqualByComparingTo("1.00");
            assertThat(result.contributions().severity()).isEqualByComparingTo("1.00");
            assertThat(result.contributions().impact()).isEqualByComparingTo("0.80");
            assertThat(result.contributions().safety()).isEqualByComparingTo("0.75");
            assertThat(result.contributions().urgency()).isEqualByComparingTo("0.50");
        }

        /**
         * FR-07 prints 3.00 for this case; with the default weights the ratings add up to 3.05 (0.60 + 0.50 + 0.40 +
         * 1.25 + 0.30). Either way the score is Medium and the safety override makes it Critical, as the
         * specification says.
         */
        @Test
        void mediumConveyorWithDamagedGuardIsCriticalBySafetyOverride() {
            PriorityCalculation result = calculate(3, 2, 2, 5, 3);

            assertThat(result.score()).isEqualByComparingTo("3.05");
            assertThat(result.scorePriority()).isEqualTo(WorkOrderPriority.MEDIUM);
            assertThat(result.safetyMinimum()).isEqualTo(WorkOrderPriority.CRITICAL);
            assertThat(result.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
            assertThat(result.raisedBySafety()).isTrue();
        }

        @Test
        void lowCriticalityPumpWithPreventiveServiceInTenDaysIsLow() {
            PriorityCalculation result = calculate(1, 1, 2, 1, 1);

            assertThat(result.score()).isEqualByComparingTo("1.20");
            assertThat(result.priority()).isEqualTo(WorkOrderPriority.LOW);
        }
    }

    @Nested
    class Bands {

        @ParameterizedTest(name = "{0} is {1}")
        @CsvSource({
                "1.00, LOW", "2.49, LOW", "2.50, MEDIUM", "3.74, MEDIUM", "3.75, HIGH", "4.49, HIGH",
                "4.50, CRITICAL", "5.00, CRITICAL"})
        void everyBandLimit(String score, WorkOrderPriority expected) {
            assertThat(PriorityCalculator.band(new BigDecimal(score))).isEqualTo(expected);
        }

        /**
         * Weights have two decimals and ratings are whole numbers, so every sum is exact; the score is still rounded
         * half up to two decimals, as FR-07 requires, before it is banded.
         */
        @Test
        void theScoreHasTwoDecimalsWithOrganizationWeights() {
            PriorityWeights thirds = weights("0.33", "0.33", "0.33", "0.00", "0.01");
            PriorityCalculation result =
                    PriorityCalculator.calculate(new PriorityFactors(5, 4, 5, 1, 1), thirds, null);

            // 1.65 + 1.32 + 1.65 + 0 + 0.01 = 4.63
            assertThat(result.score()).isEqualByComparingTo("4.63");
            assertThat(result.score().scale()).isEqualTo(2);
            assertThat(result.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
        }

        @Test
        void exactlyFourPointFiveIsCritical() {
            // 0.25·5 + 0.25·5 + 0.25·4 + 0.25·4 + 0·1 = 4.50 exactly, the lowest Critical score.
            PriorityCalculation result = PriorityCalculator.calculate(new PriorityFactors(5, 5, 4, 4, 1),
                    weights("0.25", "0.25", "0.25", "0.25", "0.00"), null);

            assertThat(result.score()).isEqualByComparingTo("4.50");
            assertThat(result.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
        }
    }

    @Nested
    class SafetyOverrides {

        @Test
        void safetyRiskFiveIsAlwaysCritical() {
            PriorityCalculation result = calculate(1, 1, 1, 5, 1);

            assertThat(result.scorePriority()).isEqualTo(WorkOrderPriority.LOW);
            assertThat(result.priority()).isEqualTo(WorkOrderPriority.CRITICAL);
        }

        @Test
        void safetyRiskFourIsAtLeastHigh() {
            assertThat(calculate(1, 1, 1, 4, 1).priority()).isEqualTo(WorkOrderPriority.HIGH);
            // A higher band than the minimum stays.
            assertThat(calculate(5, 5, 5, 4, 5).priority()).isEqualTo(WorkOrderPriority.CRITICAL);
        }

        @Test
        void lowerSafetyRisksForceNothing() {
            assertThat(PriorityCalculator.safetyMinimum(3)).isNull();
            assertThat(calculate(1, 1, 1, 3, 1).priority()).isEqualTo(WorkOrderPriority.LOW);
        }
    }

    @Test
    void weightsMustAddUpToExactlyOne() {
        assertThatThrownBy(() -> PriorityCalculator.calculate(new PriorityFactors(1, 1, 1, 1, 1),
                weights("0.20", "0.20", "0.20", "0.20", "0.10"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1.00");
    }

    @Test
    void ratingsAreFromOneToFive() {
        assertThatThrownBy(() -> new PriorityFactors(0, 1, 1, 1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PriorityFactors(1, 1, 1, 1, 6)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void weightSetVersionsCountUpFromOnePointZero() {
        assertThat(PriorityWeightSet.version(0)).isEqualTo("PRI-1.0");
        assertThat(PriorityWeightSet.version(3)).isEqualTo("PRI-1.3");
    }
}
