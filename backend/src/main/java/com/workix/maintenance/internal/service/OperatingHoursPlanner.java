package com.workix.maintenance.internal.service;

import com.workix.equipment.EquipmentMeters;
import com.workix.equipment.MeterPoint;
import com.workix.equipment.MeterTrack;
import com.workix.maintenance.MaintenanceErrorCode;
import com.workix.maintenance.internal.domain.OperatingHours;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Brings the meter readings together with schedules by operating hours (US-08.3, sub-task 08.3.1): the hours at which
 * a schedule is due and the day that is expected to be. Call it inside the organization's scope.
 */
@Component
class OperatingHoursPlanner {

    private static final BigDecimal DAYS_PER_WEEK = BigDecimal.valueOf(7);

    private final EquipmentMeters meters;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    OperatingHoursPlanner(EquipmentMeters meters, OrganizationSettingsLookup settings, Clock clock) {
        this.meters = meters;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * The running hours at which the meter in use will show {@code reading}.
     *
     * @throws BusinessRuleException {@code EQUIPMENT_HAS_NO_METER}
     */
    BigDecimal runningHoursFor(UUID equipmentId, BigDecimal reading) {
        MeterPoint now = requireMeter(equipmentId);
        // A reading from before a meter was replaced can lie below what the new meter counts.
        return now.runningHours().add(reading.subtract(now.reading())).max(BigDecimal.ZERO);
    }

    /** @throws BusinessRuleException {@code EQUIPMENT_HAS_NO_METER} */
    BigDecimal runningHoursNow(UUID equipmentId) {
        return requireMeter(equipmentId).runningHours();
    }

    /**
     * The running hours recorded at a completion: the last reading up to the end of that day, because the meter is
     * often read just after the work. Without one that early, the first reading after it.
     */
    BigDecimal runningHoursOn(UUID equipmentId, LocalDate day) {
        Instant endOfDay = day.plusDays(1).atStartOfDay(settings.timeZone()).toInstant();
        MeterTrack track = meters.tracks(endOfDay, endOfDay, equipmentId).get(equipmentId);
        if (track == null) {
            return runningHoursNow(equipmentId);
        }
        return track.points().stream().filter(point -> point.readAt().isBefore(endOfDay))
                .reduce((earlier, later) -> later).orElse(track.first()).runningHours();
    }

    /** The day the equipment is expected to reach {@code dueHours}, or did. */
    LocalDate expectedDueDate(UUID equipmentId, BigDecimal dueHours) {
        Instant now = clock.instant();
        MeterTrack track = meters.tracks(OperatingHours.usageFrom(now), now, equipmentId).get(equipmentId);
        if (track == null) {
            throw noMeter(equipmentId);
        }
        if (track.first().runningHours().compareTo(dueHours) > 0) {
            // It passed the due point longer ago than the usage window: look for the day in all readings.
            track = meters.tracks(Instant.EPOCH, now, equipmentId).get(equipmentId);
        }
        return OperatingHours.expectedDueDate(track, dueHours, now, settings.timeZone(), scheduledPerDay());
    }

    private BigDecimal scheduledPerDay() {
        return settings.workingHours().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(DAYS_PER_WEEK, 4, RoundingMode.HALF_UP);
    }

    private MeterPoint requireMeter(UUID equipmentId) {
        return meters.current(equipmentId).orElseThrow(() -> noMeter(equipmentId));
    }

    private static BusinessRuleException noMeter(UUID equipmentId) {
        return new BusinessRuleException(MaintenanceErrorCode.EQUIPMENT_HAS_NO_METER, "Equipment " + equipmentId
                + " has no meter reading yet. Record one before scheduling by operating hours.");
    }
}
