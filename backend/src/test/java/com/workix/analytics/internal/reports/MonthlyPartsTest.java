package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.analytics.internal.domain.TimeSpan;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MonthlyPartsTest {

    static final Instant NOW = Instant.parse("2026-11-02T08:00:00Z");

    static List<TimeSpan> parts(String from, String to) {
        return MonthlyParts.of(ReportingPeriod.of(LocalDate.parse(from), LocalDate.parse(to),
                ZoneId.of("Asia/Colombo"), NOW));
    }

    static TimeSpan span(String start, String end) {
        return new TimeSpan(Instant.parse(start), Instant.parse(end));
    }

    @Test
    void cutsAtTheFactorysMonthsAndEndsNow() {
        assertThat(parts("2026-09-15", "2026-11-30")).containsExactly(
                span("2026-09-14T18:30:00Z", "2026-09-30T18:30:00Z"),
                span("2026-09-30T18:30:00Z", "2026-10-31T18:30:00Z"),
                span("2026-10-31T18:30:00Z", "2026-11-02T08:00:00Z"));
    }

    @Test
    void aPeriodWithinAMonthIsOnePart() {
        assertThat(parts("2026-10-01", "2026-10-31"))
                .containsExactly(span("2026-09-30T18:30:00Z", "2026-10-31T18:30:00Z"));
    }
}
