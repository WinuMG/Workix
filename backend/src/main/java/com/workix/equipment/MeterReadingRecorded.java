package com.workix.equipment;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Someone recorded what a piece of equipment's hour meter shows (specification 8.2, US-04.3). Preventive schedules by
 * operating hours project their due date again, and the audit trail records it.
 *
 * @param readAt          when the meter was read
 * @param previousReading the reading before; {@code null} for the first one
 * @param meterReplaced   this is the first reading of a new meter
 * @param recordedBy      the user who recorded it
 */
public record MeterReadingRecorded(UUID eventId, UUID organizationId, UUID equipmentId, String assetCode,
        UUID readingId, Instant readAt, BigDecimal previousReading, BigDecimal reading, boolean meterReplaced,
        UUID recordedBy) implements OrganizationScopedEvent {
}
