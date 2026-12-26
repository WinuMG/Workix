package com.workix.equipment;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to the hour meters of the current organization's equipment for other modules (FR-02a): preventive
 * schedules by operating hours (US-08.3) and operating time from meter readings (US-12.5). Equipment without any
 * reading is left out.
 */
public interface EquipmentMeters {

    /** The newest reading. */
    Optional<MeterPoint> current(UUID equipmentId);

    /** The newest reading of each. */
    Map<UUID, MeterPoint> current(Collection<UUID> equipmentIds);

    /**
     * The readings from {@code from} to {@code to}, plus the nearest one on either side when there is one, so the
     * hours at both ends can be worked out.
     *
     * @param equipmentId {@code null} for all equipment
     */
    Map<UUID, MeterTrack> tracks(Instant from, Instant to, UUID equipmentId);
}
