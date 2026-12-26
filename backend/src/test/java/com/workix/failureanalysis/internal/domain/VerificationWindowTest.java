package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.internal.domain.FailureReport.Ratings;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** When a completed investigation is checked, and what counts as a similar failure (US-10.6), without the database. */
class VerificationWindowTest {

    static final Instant COMPLETED = Instant.parse("2026-11-02T20:00:00Z");
    static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");

    @Test
    void itRunsFromDay30ToTheEndOfDay90() {
        VerificationWindow window = new VerificationWindow(COMPLETED, ZoneOffset.UTC);

        assertThat(window.opensOn()).isEqualTo("2026-12-02");
        assertThat(window.closesOn()).isEqualTo("2027-01-31");
        assertThat(window.endsAt()).isEqualTo(Instant.parse("2027-02-01T00:00:00Z"));
        assertThat(window.hasPassed(LocalDate.parse("2027-01-31"))).isFalse();
        assertThat(window.hasPassed(LocalDate.parse("2027-02-01"))).isTrue();
    }

    @Test
    void itsDaysAreThoseOfTheFactory() {
        // 20:00 UTC is already the next day in Colombo (UTC+5:30).
        VerificationWindow window = new VerificationWindow(COMPLETED, COLOMBO);

        assertThat(window.opensOn()).isEqualTo("2026-12-03");
        assertThat(window.closesOn()).isEqualTo("2027-02-01");
        assertThat(window.endsAt()).isEqualTo(Instant.parse("2027-02-01T18:30:00Z"));
    }

    @Test
    void investigationsAreDueOnTheDayTheirWindowOpens() {
        for (ZoneId zone : List.of(ZoneOffset.UTC, COLOMBO)) {
            LocalDate opens = new VerificationWindow(COMPLETED, zone).opensOn();
            assertThat(COMPLETED).isBefore(VerificationWindow.completedBefore(opens, zone));
            assertThat(COMPLETED).isAfterOrEqualTo(VerificationWindow.completedBefore(opens.minusDays(1), zone));
        }
    }

    static FailureReport failureOf(UUID component) {
        return new FailureReport(1, UUID.randomUUID(), component, COMPLETED, "Leak", false,
                FailureCategory.HYDRAULIC, new Ratings(2, 2, 1), UUID.randomUUID());
    }

    @Test
    void onlyTwoDifferentKnownComponentsMakeItAnotherProblem() {
        UUID pump = UUID.randomUUID();
        UUID valve = UUID.randomUUID();
        List<FailureReport> aboutThePump = List.of(failureOf(pump));

        assertThat(VerificationWindow.concernsSamePart(failureOf(pump), aboutThePump)).isTrue();
        assertThat(VerificationWindow.concernsSamePart(failureOf(valve), aboutThePump)).isFalse();
        assertThat(VerificationWindow.concernsSamePart(failureOf(null), aboutThePump)).isTrue();
        assertThat(VerificationWindow.concernsSamePart(failureOf(valve), List.of(failureOf(null)))).isTrue();
        assertThat(VerificationWindow.concernsSamePart(failureOf(valve), List.of(failureOf(pump), failureOf(valve))))
                .isTrue();
    }
}
