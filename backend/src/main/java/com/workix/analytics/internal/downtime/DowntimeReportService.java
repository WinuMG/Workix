package com.workix.analytics.internal.downtime;

import com.workix.analytics.AnalyticsErrorCode;
import com.workix.analytics.internal.downtime.DowntimeReport.Period;
import com.workix.equipment.EquipmentPlacements;
import com.workix.equipment.EquipmentPlacements.EquipmentPlacement;
import com.workix.failureanalysis.DowntimeRecords;
import com.workix.failureanalysis.DowntimeRecords.DowntimeRecord;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.BusinessRuleException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Downtime analytics (US-12.6, FR-09): reads the recorded downtime and lets {@link DowntimeCalculator} add it up. */
@Service
public class DowntimeReportService {

    static final int DEFAULT_MONTHS = 12;
    static final int MAX_YEARS = 5;

    private final DowntimeRecords downtime;
    private final EquipmentPlacements equipment;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    DowntimeReportService(DowntimeRecords downtime, EquipmentPlacements equipment,
            OrganizationSettingsLookup settings, Clock clock) {
        this.downtime = downtime;
        this.equipment = equipment;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * @param from         first day; {@code null} for the first day of the month 11 months before {@code to}
     * @param to           last day; {@code null} for today
     * @param departmentId only equipment that is in this department now; {@code null} for all
     * @param equipmentId  only this equipment; {@code null} for all
     */
    @Transactional(readOnly = true)
    public DowntimeReport report(LocalDate from, LocalDate to, UUID departmentId, UUID equipmentId) {
        Instant now = clock.instant();
        Period period = period(from, to, now);
        List<DowntimeRecord> records = downtime.overlapping(period.start(), period.end(), equipmentId);
        Map<UUID, EquipmentPlacement> placements = equipment.findAll(
                records.stream().map(DowntimeRecord::equipmentId).collect(Collectors.toSet()));
        if (departmentId != null) {
            records = records.stream()
                    .filter(record -> departmentId.equals(placements.get(record.equipmentId()).departmentId()))
                    .toList();
        }
        return DowntimeCalculator.calculate(period, now, records, placements);
    }

    private Period period(LocalDate from, LocalDate to, Instant now) {
        ZoneId zone = settings.timeZone();
        LocalDate last = to != null ? to : LocalDate.ofInstant(now, zone);
        LocalDate first = from != null ? from : last.withDayOfMonth(1).minusMonths(DEFAULT_MONTHS - 1);
        if (last.isBefore(first)) {
            throw new BusinessRuleException(AnalyticsErrorCode.INVALID_PERIOD, "The period ends before it starts.");
        }
        if (last.isAfter(first.plusYears(MAX_YEARS))) {
            throw new BusinessRuleException(AnalyticsErrorCode.INVALID_PERIOD,
                    "The period can be at most " + MAX_YEARS + " years.");
        }
        return new Period(first, last, zone);
    }
}
