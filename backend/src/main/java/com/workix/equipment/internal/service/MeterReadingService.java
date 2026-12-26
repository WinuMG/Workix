package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentErrorCode;
import com.workix.equipment.MeterReadingRecorded;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.equipment.internal.domain.MeterReading;
import com.workix.equipment.internal.domain.MeterReadingRepository;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Recording what the hour meter shows, and the readings so far (US-04.3, FR-02a). The newest reading is also the
 * equipment's current one.
 */
@Service
public class MeterReadingService {

    static final String INITIAL_NOTE = "Reading when the equipment was registered";

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "readAt");

    private final MeterReadingRepository readings;
    private final EquipmentRepository equipment;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    MeterReadingService(MeterReadingRepository readings, EquipmentRepository equipment, UserDirectory users,
            CurrentUserProvider currentUser, ApplicationEventPublisher events, Clock clock) {
        this.readings = readings;
        this.equipment = equipment;
        this.users = users;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /** @param recordedBy {@code null} for readings that came with the equipment record */
    public record ReadingView(MeterReading reading, UserSummary recordedBy) {
    }

    /** Newest first; also for retired equipment. */
    @Transactional(readOnly = true)
    public Page<ReadingView> list(UUID equipmentId, Pageable pageable) {
        if (!equipment.existsById(equipmentId)) {
            throw NotFoundException.of("Equipment", equipmentId);
        }
        Page<MeterReading> page = readings.findByEquipmentId(equipmentId,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST));
        Map<UUID, UserSummary> people = users.findUsers(page.getContent().stream()
                .map(MeterReading::getRecordedBy).filter(Objects::nonNull).distinct().toList());
        return page.map(reading -> new ReadingView(reading,
                reading.getRecordedBy() == null ? null : people.get(reading.getRecordedBy())));
    }

    /**
     * Records a reading and makes it the equipment's current one. The equipment is locked, so of two people recording
     * at the same moment the second is checked against the first one's reading.
     *
     * @param readAt        when the meter was read; {@code null} for now
     * @param meterReplaced the reading is the first one of a new meter, so it may be lower than the previous one
     * @throws BusinessRuleException {@code EQUIPMENT_RETIRED}, {@code METER_READ_IN_FUTURE},
     *                               {@code METER_READING_NOT_AFTER_PREVIOUS} or {@code METER_READING_TOO_LOW}
     */
    @Transactional
    public ReadingView record(UUID equipmentId, BigDecimal value, Instant readAt, boolean meterReplaced, String note) {
        UUID by = currentUser.require().userId();
        Equipment item = equipment.findLockedById(equipmentId)
                .orElseThrow(() -> NotFoundException.of("Equipment", equipmentId));
        Instant now = clock.instant();
        // The database keeps microseconds; the order of two readings must not depend on what it cuts off.
        Instant at = (readAt == null ? now : readAt).truncatedTo(ChronoUnit.MICROS);
        if (at.isAfter(now)) {
            throw new BusinessRuleException(EquipmentErrorCode.METER_READ_IN_FUTURE,
                    "The meter cannot have been read in the future.");
        }
        MeterReading previous = readings.findFirstByEquipmentIdOrderByReadAtDesc(equipmentId).orElse(null);
        item.recordMeterReading(value);
        MeterReading saved = readings.saveAndFlush(previous == null
                ? MeterReading.first(equipmentId, at, value, note, by)
                : MeterReading.after(previous, at, value, meterReplaced, note, by));
        events.publishEvent(new MeterReadingRecorded(UUID.randomUUID(), saved.getOrganizationId(), equipmentId,
                item.getAssetCode(), saved.getId(), at, previous == null ? null : previous.getReading(), value,
                saved.isMeterReplaced(), by));
        return new ReadingView(saved, users.findUsers(List.of(by)).get(by));
    }
}
