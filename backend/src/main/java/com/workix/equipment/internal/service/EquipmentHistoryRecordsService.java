package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentHistoryRecords;
import com.workix.equipment.EquipmentHistorySource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Merges the records of all {@link EquipmentHistorySource}s of a period, for reports (US-12.3). */
@Service
class EquipmentHistoryRecordsService implements EquipmentHistoryRecords {

    /** At the same moment the breakdown comes before the repair it caused: the kinds are listed newest first. */
    private static final Comparator<HistoryRecord> OLDEST_FIRST =
            Comparator.comparing((HistoryRecord row) -> row.entry().at())
                    .thenComparing(HistoryRecord::kind, Comparator.reverseOrder())
                    .thenComparing(row -> row.entry().id());

    private final ObjectProvider<EquipmentHistorySource> sources;

    EquipmentHistoryRecordsService(ObjectProvider<EquipmentHistorySource> sources) {
        this.sources = sources;
    }

    @Override
    @Transactional(readOnly = true)
    public long count(Instant from, Instant to, UUID equipmentId) {
        return sources.stream().mapToLong(source -> source.countBetween(from, to, equipmentId)).sum();
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistoryRecord> between(Instant from, Instant to, UUID equipmentId) {
        List<HistoryRecord> records = new ArrayList<>();
        sources.forEach(source -> source.between(from, to, equipmentId).forEach(found ->
                records.add(new HistoryRecord(found.equipmentId(), source.kind(), found.entry()))));
        records.sort(OLDEST_FIRST);
        return records;
    }
}
