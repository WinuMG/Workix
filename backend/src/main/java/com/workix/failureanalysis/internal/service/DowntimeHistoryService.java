package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.DowntimeHistory;
import com.workix.failureanalysis.internal.domain.DowntimeHistoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
class DowntimeHistoryService implements DowntimeHistory {

    /** Stands in for "no equipment chosen": PostgreSQL cannot tell the type of a bare null parameter. */
    private static final UUID NONE = new UUID(0, 0);

    private final DowntimeHistoryRepository history;

    DowntimeHistoryService(DowntimeHistoryRepository history) {
        this.history = history;
    }

    @Override
    @Transactional(readOnly = true)
    public List<DowntimePeriod> overlapping(Instant from, Instant to, UUID equipmentId) {
        return history.findOverlapping(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId)
                .stream()
                .map(event -> new DowntimePeriod(event.getEquipmentId(), event.getStartedAt(), event.getEndedAt(),
                        event.getReason().planned(), event.getFailureReportId()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Failure> failures(Instant from, Instant to, UUID equipmentId) {
        return history.findFailures(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId)
                .stream()
                .map(row -> new Failure(row.getEquipmentId(), row.getFailedAt()))
                .toList();
    }
}
