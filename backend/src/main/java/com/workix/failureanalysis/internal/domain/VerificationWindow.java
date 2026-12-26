package com.workix.failureanalysis.internal.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The time in which a completed investigation has to prove itself (US-10.6), in days of the factory's time zone. The
 * check starts {@value #FIRST_CHECK_AFTER_DAYS} days after the completion, so the actions had time to work, and looks
 * at every failure since the completion. It passes when day {@value #LAST_DAY} ended without a similar one.
 */
public record VerificationWindow(Instant completedAt, ZoneId zone) {

    public static final int FIRST_CHECK_AFTER_DAYS = 30;
    public static final int LAST_DAY = 90;

    public VerificationWindow {
        Objects.requireNonNull(completedAt, "completedAt");
        Objects.requireNonNull(zone, "zone");
    }

    /** Investigations completed before this moment are due for a check today. */
    public static Instant completedBefore(LocalDate today, ZoneId zone) {
        return today.minusDays(FIRST_CHECK_AFTER_DAYS - 1L).atStartOfDay(zone).toInstant();
    }

    /** The first day it is checked. */
    public LocalDate opensOn() {
        return completedOn().plusDays(FIRST_CHECK_AFTER_DAYS);
    }

    /** The last day on which a similar failure counts. */
    public LocalDate closesOn() {
        return completedOn().plusDays(LAST_DAY);
    }

    /** The moment the window ends: midnight after its last day. */
    public Instant endsAt() {
        return closesOn().plusDays(1).atStartOfDay(zone).toInstant();
    }

    public boolean hasPassed(LocalDate today) {
        return today.isAfter(closesOn());
    }

    /**
     * Whether a failure of the same kind (equipment and category, which the query already compared) concerns the same
     * part. Only two different known components make it another problem: a report without a component may be about any
     * of them.
     *
     * @param investigated the failures the investigation covered
     */
    public static boolean concernsSamePart(FailureReport failure, Collection<FailureReport> investigated) {
        Set<UUID> components = new HashSet<>();
        investigated.forEach(report -> components.add(report.getComponentId()));
        return failure.getComponentId() == null || components.contains(null)
                || components.contains(failure.getComponentId());
    }

    private LocalDate completedOn() {
        return LocalDate.ofInstant(completedAt, zone);
    }
}
