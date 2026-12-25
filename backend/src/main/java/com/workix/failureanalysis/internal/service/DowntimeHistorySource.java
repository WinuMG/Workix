package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentHistorySource;
import com.workix.failureanalysis.internal.domain.DowntimeEventRepository;
import com.workix.identity.Permission;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** The downtime in an equipment's history (US-04.2), at the moment it started. */
@Component
class DowntimeHistorySource implements EquipmentHistorySource {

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
                .map(event -> new Entry(event.getId(), null, event.getNotes(), event.getReason().name(),
                        event.isOpen() ? "OPEN" : "CLOSED", event.getStartedAt(), event.getEndedAt()))
                .toList();
    }
}
