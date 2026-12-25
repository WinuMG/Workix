package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.DowntimeRecords;
import com.workix.failureanalysis.internal.domain.DowntimeEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
class DowntimeRecordsService implements DowntimeRecords {

    private final DowntimeEventRepository downtime;

    DowntimeRecordsService(DowntimeEventRepository downtime) {
        this.downtime = downtime;
    }

    @Override
    @Transactional(readOnly = true)
    public List<DowntimeRecord> overlapping(Instant from, Instant to, UUID equipmentId) {
        return equipmentId == null
                ? downtime.findRecordsOverlapping(from, to)
                : downtime.findRecordsOverlapping(from, to, equipmentId);
    }
}
