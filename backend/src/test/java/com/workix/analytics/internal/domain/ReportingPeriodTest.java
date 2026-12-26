package com.workix.analytics.internal.domain;

import com.workix.analytics.AnalyticsErrorCode;
import com.workix.analytics.internal.domain.ReportingPeriod.Part;
import com.workix.analytics.internal.domain.ReportingPeriod.Step;
import com.workix.shared.error.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportingPeriodTest {

    static final Instant NOW = Instant.parse("2026-11-10T20:00:00Z");
    static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");

    static ReportingPeriod utc(String from, String to) {
        return ReportingPeriod.of(LocalDate.parse(from), LocalDate.parse(to), ZoneOffset.UTC, NOW);
    }

    @Test
    void daysAreThoseOfTheFactoryNotOfUtc() {
        // Colombo is 5:30 ahead, so its 2 November runs from 18:30 UTC on the 1st to 18:30 UTC on the 2nd.
        ReportingPeriod period =
                ReportingPeriod.of(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 2), COLOMBO, NOW);

        assertThat(period.span()).isEqualTo(
                new TimeSpan(Instant.parse("2026-11-01T18:30:00Z"), Instant.parse("2026-11-02T18:30:00Z")));
        // At 20:00 UTC it is already 1:30 on the 11th there.
        assertThat(period.today()).isEqualTo(LocalDate.of(2026, 11, 11));
    }

    @Test
    void withoutDatesItIsTheLast30DaysUpToNow() {
        ReportingPeriod period = ReportingPeriod.of(null, null, ZoneOffset.UTC, NOW);

        assertThat(period.from()).isEqualTo(LocalDate.of(2026, 10, 12));
        assertThat(period.to()).isEqualTo(LocalDate.of(2026, 11, 10));
        assertThat(period.span().end()).isEqualTo(NOW);
    }

    @Test
    void whatIsStillToComeDoesNotCount() {
        ReportingPeriod month = utc("2026-11-01", "2026-11-30");

        assertThat(month.span().end()).isEqualTo(NOW);
        assertThat(month.lastDaySoFar()).isEqualTo(LocalDate.of(2026, 11, 10));
        assertThat(month.parts()).hasSize(10);
        assertThat(month.parts().getLast().span().end()).isEqualTo(NOW);
    }

    @Test
    void impossiblePeriodsAreRefused() {
        assertInvalid("2026-11-05", "2026-11-04");
        assertInvalid("2026-11-11", "2026-11-12");
        assertInvalid("2021-11-09", "2026-11-10");
        assertThat(utc("2021-11-10", "2026-11-10").step()).isEqualTo(Step.MONTH);
    }

    static void assertInvalid(String from, String to) {
        assertThatThrownBy(() -> utc(from, to)).isInstanceOfSatisfying(BusinessRuleException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(AnalyticsErrorCode.INVALID_PERIOD));
    }

    @Test
    void longerPeriodsGetLongerSteps() {
        assertThat(utc("2026-10-01", "2026-10-31").step()).isEqualTo(Step.DAY);
        assertThat(utc("2026-10-01", "2026-11-01").step()).isEqualTo(Step.WEEK);
        assertThat(utc("2026-05-01", "2026-10-31").step()).isEqualTo(Step.MONTH);
    }

    @Test
    void weeksStartOnMondayAndMonthsOnTheFirst() {
        // 1 October 2026 is a Thursday.
        assertThat(utc("2026-10-01", "2026-11-04").parts()).extracting(Part::from).containsExactly(
                LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 12),
                LocalDate.of(2026, 10, 19), LocalDate.of(2026, 10, 26), LocalDate.of(2026, 11, 2));
        assertThat(utc("2026-01-15", "2026-10-31").parts()).extracting(Part::from)
                .startsWith(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 1)).hasSize(10);
        assertThat(utc("2026-10-01", "2026-11-04").parts().getLast().to()).isEqualTo(LocalDate.of(2026, 11, 4));
    }
}
