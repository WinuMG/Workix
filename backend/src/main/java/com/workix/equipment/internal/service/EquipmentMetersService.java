package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentMeters;
import com.workix.equipment.MeterPoint;
import com.workix.equipment.MeterTrack;
import com.workix.equipment.internal.domain.MeterReading;
import com.workix.equipment.internal.domain.MeterReadingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static java.util.stream.Collectors.collectingAndThen;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;

@Service
class EquipmentMetersService implements EquipmentMeters {

    private final MeterReadingRepository readings;

    EquipmentMetersService(MeterReadingRepository readings) {
        this.readings = readings;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MeterPoint> current(UUID equipmentId) {
        return readings.findFirstByEquipmentIdOrderByReadAtDesc(equipmentId).map(MeterReading::toPoint);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, MeterPoint> current(Collection<UUID> equipmentIds) {
        return equipmentIds.isEmpty() ? Map.of() : readings.findNewest(equipmentIds).stream()
                .collect(toMap(MeterReading::getEquipmentId, MeterReading::toPoint));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, MeterTrack> tracks(Instant from, Instant to, UUID equipmentId) {
        return readings.findAround(from, to, equipmentId).stream().collect(groupingBy(MeterReading::getEquipmentId,
                mapping(MeterReading::toPoint, collectingAndThen(toList(), MeterTrack::new))));
    }
}
