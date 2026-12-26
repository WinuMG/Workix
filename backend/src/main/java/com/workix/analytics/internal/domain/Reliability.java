package com.workix.analytics.internal.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

/**
 * The reliability figures of one piece of equipment, or of several added up, for a reporting period. These are the
 * binding definitions of FR-09:
 * <ul>
 * <li>operating time OT = scheduled time ST − planned downtime PD − unplanned downtime UD</li>
 * <li>or, when the organization chose it and the readings cover the period, OT = the hour-meter difference
 * (US-12.5)</li>
 * <li>MTBF = OT ÷ failures, MTTR = repair time ÷ repair events</li>
 * <li>availability = OT ÷ (OT + UD) × 100; planned stops are not lost availability</li>
 * </ul>
 *
 * @param metered      how many pieces of equipment have their operating time from the hour meter
 * @param failures     breakdowns where the equipment stopped
 * @param repairs      closed unplanned downtime events linked to a breakdown report
 * @param repairTime   how long those lasted within the period
 * @param downtimeCost unplanned downtime hours × the equipment's cost per hour
 */
public record Reliability(Duration scheduled, Duration planned, Duration unplanned, Duration operating, int metered,
        int failures, int repairs, Duration repairTime, BigDecimal downtimeCost) {

    public static final Reliability NONE = new Reliability(Duration.ZERO, Duration.ZERO, Duration.ZERO,
            Duration.ZERO, 0, 0, 0, Duration.ZERO, Amounts.money(BigDecimal.ZERO));

    /**
     * Without a meter the operating time follows from the rest. It is never negative: a stop can outlast the hours that
     * were scheduled.
     *
     * @param meterTime the hour-meter difference, or {@code null} to use the scheduled time
     */
    static Reliability of(Duration scheduled, Duration planned, Duration unplanned, Duration meterTime, int failures,
            int repairs, Duration repairTime, BigDecimal costPerHour) {
        Duration operating = meterTime != null ? meterTime : scheduled.minus(planned).minus(unplanned);
        return new Reliability(scheduled, planned, unplanned, operating.isNegative() ? Duration.ZERO : operating,
                meterTime == null ? 0 : 1, failures, repairs, repairTime, Amounts.cost(unplanned, costPerHour));
    }

    /** Both together, so a figure for several machines weighs each by its hours and events. */
    public Reliability plus(Reliability other) {
        return new Reliability(scheduled.plus(other.scheduled), planned.plus(other.planned),
                unplanned.plus(other.unplanned), operating.plus(other.operating), metered + other.metered,
                failures + other.failures, repairs + other.repairs, repairTime.plus(other.repairTime), downtimeCost.add(other.downtimeCost));
    }

    /** Mean time between failures; empty when there were no failures, which is not the same as endless. */
    public Optional<Duration> mtbf() {
        return failures == 0 ? Optional.empty() : Optional.of(operating.dividedBy(failures));
    }

    /** Mean time to repair; empty when no repair ended. */
    public Optional<Duration> mttr() {
        return repairs == 0 ? Optional.empty() : Optional.of(repairTime.dividedBy(repairs));
    }

    /** Percent with one decimal; empty when the equipment neither ran nor was down unplanned. */
    public Optional<BigDecimal> availability() {
        long lostOrRunning = operating.plus(unplanned).toMillis();
        return lostOrRunning == 0
                ? Optional.empty()
                : Optional.of(Amounts.percent(operating.toMillis(), lostOrRunning));
    }

    public boolean hasDowntime() {
        return !planned.isZero() || !unplanned.isZero();
    }
}
