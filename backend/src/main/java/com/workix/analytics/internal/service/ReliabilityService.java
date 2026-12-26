package com.workix.analytics.internal.service;

import com.workix.analytics.internal.domain.Reliability;
import com.workix.analytics.internal.domain.ReliabilityCalculator;
import com.workix.analytics.internal.domain.ReliabilityCalculator.Downtime;
import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.analytics.internal.domain.WorkingCalendar;
import com.workix.equipment.EquipmentFleet;
import com.workix.equipment.EquipmentFleet.FleetEquipment;
import com.workix.equipment.EquipmentMeters;
import com.workix.equipment.MeterTrack;
import com.workix.failureanalysis.DowntimeHistory;
import com.workix.failureanalysis.DowntimeHistory.DowntimePeriod;
import com.workix.failureanalysis.DowntimeHistory.Failure;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Downtime, MTTR, MTBF, availability and downtime cost of the current organization (FR-09, US-12.1). The definitions
 * are in {@link Reliability}; this class brings the data together.
 */
@Service
public class ReliabilityService {

    private final OrganizationSettingsLookup settings;
    private final EquipmentFleet fleet;
    private final DowntimeHistory history;
    private final EquipmentMeters meters;
    private final Clock clock;

    ReliabilityService(OrganizationSettingsLookup settings, EquipmentFleet fleet, DowntimeHistory history,
            EquipmentMeters meters, Clock clock) {
        this.settings = settings;
        this.fleet = fleet;
        this.history = history;
        this.meters = meters;
        this.clock = clock;
    }

    /**
     * @param meterBased the organization takes operating time from hour meters where their readings cover the period
     *                   (US-12.5)
     * @param equipment  every piece that was in service or down in the period, by asset code
     */
    public record Report(ReportingPeriod period, String currency, boolean meterBased, Reliability total,
            List<EquipmentReliability> equipment, List<TrendPoint> trend) {
    }

    public record EquipmentReliability(FleetEquipment equipment, Reliability figures) {
    }

    public record TrendPoint(LocalDate from, LocalDate to, Downtime downtime) {
    }

    /**
     * The period in the factory's time zone.
     *
     * @throws com.workix.shared.error.BusinessRuleException {@code INVALID_PERIOD}
     */
    @Transactional(readOnly = true)
    public ReportingPeriod period(LocalDate from, LocalDate to) {
        return ReportingPeriod.of(from, to, settings.timeZone(), clock.instant());
    }

    /**
     * @param equipmentId {@code null} for all equipment
     * @throws NotFoundException when the equipment does not exist in the organization
     */
    @Transactional(readOnly = true)
    public Report report(ReportingPeriod period, UUID equipmentId) {
        List<FleetEquipment> equipment = equipmentId == null
                ? fleet.all()
                : List.of(fleet.find(equipmentId).orElseThrow(() -> NotFoundException.of("Equipment", equipmentId)));
        Instant start = period.span().start();
        Instant end = period.span().end();
        Map<UUID, List<DowntimePeriod>> downtime = history.overlapping(start, end, equipmentId).stream()
                .collect(Collectors.groupingBy(DowntimePeriod::equipmentId));
        Map<UUID, List<Failure>> failures = history.failures(start, end, equipmentId).stream()
                .collect(Collectors.groupingBy(Failure::equipmentId));
        boolean meterBased = settings.meterBasedOperatingTime();
        Map<UUID, MeterTrack> tracks = meterBased ? meters.tracks(start, end, equipmentId) : Map.of();

        ReliabilityCalculator calculator = new ReliabilityCalculator(period,
                new WorkingCalendar(period.zone(), settings.workingHours()));
        List<EquipmentReliability> perEquipment = new ArrayList<>();
        Reliability total = Reliability.NONE;
        for (FleetEquipment item : equipment) {
            Reliability figures = calculator.of(item, downtime.getOrDefault(item.id(), List.of()),
                    failures.getOrDefault(item.id(), List.of()), tracks.get(item.id()));
            total = total.plus(figures);
            if (!figures.scheduled().isZero() || figures.hasDowntime()) {
                perEquipment.add(new EquipmentReliability(item, figures));
            }
        }
        return new Report(period, settings.currency(), meterBased, total, perEquipment,
                trend(period, calculator, equipment, downtime));
    }

    private static List<TrendPoint> trend(ReportingPeriod period, ReliabilityCalculator calculator,
            List<FleetEquipment> equipment, Map<UUID, List<DowntimePeriod>> downtime) {
        List<FleetEquipment> down = equipment.stream().filter(item -> downtime.containsKey(item.id())).toList();
        return period.parts().stream()
                .map(part -> new TrendPoint(part.from(), part.to(), down.stream()
                        .map(item -> calculator.downtimeIn(part, item, downtime.get(item.id())))
                        .reduce(Downtime.NONE, Downtime::plus)))
                .toList();
    }
}
