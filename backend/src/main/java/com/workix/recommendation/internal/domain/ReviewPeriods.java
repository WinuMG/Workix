package com.workix.recommendation.internal.domain;

import java.time.LocalDate;

/**
 * The days a review compares (US-13.4), in the factory's time zone: as many days up to the one the recommendation was
 * found on as there are after the one it was completed on.
 */
public record ReviewPeriods(Days before, Days after) {

    /** Days, both inclusive. */
    public record Days(LocalDate from, LocalDate to) {
    }

    /** @param length 90 days (FR-10) */
    public static ReviewPeriods of(LocalDate foundOn, LocalDate completedOn, int length) {
        return new ReviewPeriods(new Days(foundOn.minusDays(length - 1L), foundOn),
                new Days(completedOn.plusDays(1), completedOn.plusDays(length)));
    }
}
