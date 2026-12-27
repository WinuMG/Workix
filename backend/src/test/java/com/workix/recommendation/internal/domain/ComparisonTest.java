package com.workix.recommendation.internal.domain;

import com.workix.recommendation.ReviewOutcome;
import com.workix.recommendation.internal.domain.Comparison.Better;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** What the numbers of a review suggest, and which days it compares (US-13.4). */
class ComparisonTest {

    @ParameterizedTest
    @CsvSource({
            // Less than 10% either way is no change; exactly 10% counts.
            "HIGHER, 100, 109.99, NO_CHANGE", "HIGHER, 100, 110, IMPROVED", "HIGHER, 100, 90, WORSE",
            "LOWER, 100, 90.01, NO_CHANGE", "LOWER, 100, 90, IMPROVED", "LOWER, 100, 110, WORSE",
            "LOWER, 3, 0, IMPROVED", "LOWER, 0, 1, WORSE", "HIGHER, 0, 1, IMPROVED", "LOWER, 0, 0, NO_CHANGE"})
    void suggestsByDirectionAndSize(Better better, BigDecimal before, BigDecimal after, ReviewOutcome expected) {
        assertThat(new Comparison("Measure", null, before, after, better, null).suggestion(10)).contains(expected);
    }

    @Test
    void withoutNumbersThereIsNoSuggestion() {
        assertThat(Comparison.notMeasured("Mean time to repair", "No repair").suggestion(10)).isEmpty();
    }

    @Test
    void bothPeriodsAreAsLongAndLeaveOutTheWorkInBetween() {
        ReviewPeriods periods = ReviewPeriods.of(LocalDate.of(2026, 3, 31), LocalDate.of(2026, 5, 10), 90);
        assertThat(periods.before()).isEqualTo(
                new ReviewPeriods.Days(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31)));
        assertThat(periods.after()).isEqualTo(
                new ReviewPeriods.Days(LocalDate.of(2026, 5, 11), LocalDate.of(2026, 8, 8)));
    }
}
