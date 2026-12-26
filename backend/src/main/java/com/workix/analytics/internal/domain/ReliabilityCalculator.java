package com.workix.analytics.internal.domain;

import com.workix.equipment.EquipmentFleet.FleetEquipment;
import com.workix.equipment.MeterTrack;
import com.workix.failureanalysis.DowntimeHistory.DowntimePeriod;
import com.workix.failureanalysis.DowntimeHistory.Failure;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;

/**
 * Works out FR-09 for one reporting period (US-12.1). Downtime is cut off at the edges of the period and of the time
 * the equipment was in service (from its installation date until it was retired); downtime that is still open counts
 * up to now.
 */
public final class ReliabilityCalculator {

    private final ReportingPeriod period;
    private final WorkingCalendar calendar;

    public ReliabilityCalculator(ReportingPeriod period, WorkingCalendar calendar) {
        this.period = period;
        this.calendar = calendar;
    }

    /**
     * The figures of one piece of equipment.
     *
     * @param downtime its downtime events, which never overlap; those outside the period count for nothing
     * @param failures its breakdowns that stopped it
     */
    public Reliability of(FleetEquipment equipment, Collection<DowntimePeriod> downtime,
            Collection<Failure> failures) {
        return of(equipment, downtime, failures, null);
    }

    /**
     * The same, with the operating time from the hour meter when its readings cover the period (US-12.5).
     *
     * @param meter the readings around the period; {@code null} to use the scheduled time
     */
    public Reliability of(FleetEquipment equipment, Collection<DowntimePeriod> downtime,
            Collection<Failure> failures, MeterTrack meter) {
        TimeSpan inService = inService(equipment);
        Duration planned = Duration.ZERO;
        Duration unplanned = Duration.ZERO;
        Duration repairTime = Duration.ZERO;
        int repairs = 0;
        for (DowntimePeriod event : downtime) {
            TimeSpan part = soFar(event).clipTo(inService);
            if (part.isEmpty()) {
                continue;
            }
            if (event.planned()) {
                planned = planned.plus(part.duration());
                continue;
            }
            unplanned = unplanned.plus(part.duration());
            if (event.endedAt() != null && event.failureReportId() != null) {
                repairs++;
                repairTime = repairTime.plus(part.duration());
            }
        }
        int failed = (int) failures.stream().filter(failure -> inService.contains(failure.failedAt())).count();
        return Reliability.of(calendar.scheduled(inService), planned, unplanned,
                MeteredTime.in(inService, meter, period.zone()).orElse(null), failed, repairs, repairTime,
                equipment.downtimeCostPerHour());
    }

    /** Planned and unplanned downtime of one piece of equipment in one part of the period. */
    public Downtime downtimeIn(ReportingPeriod.Part part, FleetEquipment equipment,
            Collection<DowntimePeriod> downtime) {
        TimeSpan inService = inService(equipment).clipTo(part.span());
        Downtime total = Downtime.NONE;
        for (DowntimePeriod event : downtime) {
            Duration lasted = soFar(event).clipTo(inService).duration();
            total = total.plus(event.planned()
                    ? new Downtime(lasted, Duration.ZERO)
                    : new Downtime(Duration.ZERO, lasted));
        }
        return total;
    }

    /** The part of the period in which the equipment was installed and not yet retired. */
    private TimeSpan inService(FleetEquipment equipment) {
        Instant installed = equipment.installationDate() == null
                ? period.span().start()
                : equipment.installationDate().atStartOfDay(period.zone()).toInstant();
        Instant retired = equipment.retiredAt() == null ? period.span().end() : equipment.retiredAt();
        return new TimeSpan(installed, retired).clipTo(period.span());
    }

    /** The period never ends after now, so an open event up to its end is an event up to now, or cut off before. */
    private TimeSpan soFar(DowntimePeriod event) {
        Instant end = event.endedAt() == null ? period.span().end() : event.endedAt();
        return new TimeSpan(event.startedAt(), end);
    }

    /** One bar of the downtime trend. */
    public record Downtime(Duration planned, Duration unplanned) {

        public static final Downtime NONE = new Downtime(Duration.ZERO, Duration.ZERO);

        public Downtime plus(Downtime other) {
            return new Downtime(planned.plus(other.planned), unplanned.plus(other.unplanned));
        }
    }
}
