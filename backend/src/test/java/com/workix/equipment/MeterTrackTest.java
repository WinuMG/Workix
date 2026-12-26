package com.workix.equipment;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What readings say about the time in between (US-08.3, US-12.5). */
class MeterTrackTest {

    static final Instant DAY_1 = Instant.parse("2026-11-01T00:00:00Z");
    static final Instant DAY_3 = Instant.parse("2026-11-03T00:00:00Z");
    static final Instant DAY_5 = Instant.parse("2026-11-05T00:00:00Z");

    /** 20 hours in the first two days, nothing in the next two. */
    static final MeterTrack TRACK = new MeterTrack(List.of(point(DAY_1, "100.0"), point(DAY_3, "120.0"),
            point(DAY_5, "120.0")));

    static MeterPoint point(Instant at, String hours) {
        return new MeterPoint(at, new BigDecimal(hours), new BigDecimal(hours));
    }

    @Test
    void hoursBetweenTwoReadingsAreSpreadEvenly() {
        assertThat(TRACK.runningHoursAt(DAY_1).orElseThrow()).isEqualByComparingTo("100");
        assertThat(TRACK.runningHoursAt(Instant.parse("2026-11-01T12:00:00Z")).orElseThrow())
                .isEqualByComparingTo("105");
        assertThat(TRACK.runningHoursAt(DAY_3).orElseThrow()).isEqualByComparingTo("120");
        assertThat(TRACK.runningHoursAt(DAY_5).orElseThrow()).isEqualByComparingTo("120");
    }

    @Test
    void nothingIsKnownOutsideTheReadings() {
        assertThat(TRACK.runningHoursAt(DAY_1.minusSeconds(1))).isEmpty();
        assertThat(TRACK.runningHoursAt(DAY_5.plusSeconds(1))).isEmpty();
    }

    @Test
    void saysWhenANumberOfHoursWasReached() {
        assertThat(TRACK.reachedAt(new BigDecimal("110"))).contains(Instant.parse("2026-11-02T00:00:00Z"));
        // Reached with the second reading; the machine then stood still.
        assertThat(TRACK.reachedAt(new BigDecimal("120"))).contains(DAY_3);
        assertThat(TRACK.reachedAt(new BigDecimal("90"))).contains(DAY_1);
        assertThat(TRACK.reachedAt(new BigDecimal("120.1"))).isEmpty();
    }

    @Test
    void needsAReading() {
        assertThatThrownBy(() -> new MeterTrack(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
