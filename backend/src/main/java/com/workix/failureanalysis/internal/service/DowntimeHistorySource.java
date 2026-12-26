package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentHistorySource;
import com.workix.failureanalysis.internal.domain.DowntimeEvent;
import com.workix.failureanalysis.internal.domain.DowntimeEventRepository;
import com.workix.identity.Permission;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The downtime in an equipment's history (US-04.2), at the moment it started. */
@Component
class DowntimeHistorySource implements EquipmentHistorySource {

    /** Stands in for "no equipment chosen": PostgreSQL cannot tell the type of a bare null parameter. */
    private static final UUID NONE = new UUID(0, 0);

    private final DowntimeEventRepository downtime;

    DowntimeHistorySource(DowntimeEventRepository downtime) {
        this.downtime = downtime;
    }

    @Override
    public Kind kind() {
        return Kind.DOWNTIME;
    }

    @Override
    public Permission readPermission() {
        return Permission.DOWNTIME_READ;
    }

    @Override
    @Transactional(readOnly = true)
    public long count(UUID equipmentId) {
        return downtime.countByEquipmentId(equipmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Entry> newest(UUID equipmentId, int limit) {
        return downtime.findByEquipmentIdOrderByStartedAtDescIdDesc(equipmentId, Limit.of(limit)).stream()
                .map(DowntimeHistorySource::entry)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countBetween(Instant from, Instant to, UUID equipmentId) {
        return downtime.countBetween(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentEntry> between(Instant from, Instant to, UUID equipmentId) {
        return downtime.findBetween(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId).stream()
                .map(event -> new EquipmentEntry(event.getEquipmentId(), entry(event)))
                .toList();
    }

    private static Entry entry(DowntimeEvent event) {
        return new Entry(event.getId(), null, event.getNotes(), event.getReason().name(),
                event.isOpen() ? "OPEN" : "CLOSED", event.getStartedAt(), event.getEndedAt());
    }
}
