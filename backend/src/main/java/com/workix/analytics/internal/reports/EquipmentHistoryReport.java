package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.analytics.internal.domain.TimeSpan;
import com.workix.analytics.internal.service.ReliabilityService;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentHistoryRecords;
import com.workix.equipment.EquipmentHistoryRecords.HistoryRecord;
import com.workix.equipment.EquipmentHistorySource.Entry;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Everything that happened to the equipment in the period, oldest first (US-04.2, US-12.3). */
@Component
class EquipmentHistoryReport implements ReportSource {

    private final EquipmentHistoryRecords history;
    private final EquipmentCatalog equipment;
    private final ReliabilityService periods;
    private final EntityManager entityManager;

    EquipmentHistoryReport(EquipmentHistoryRecords history, EquipmentCatalog equipment, ReliabilityService periods,
            EntityManager entityManager) {
        this.history = history;
        this.equipment = equipment;
        this.periods = periods;
        this.entityManager = entityManager;
    }

    @Override
    public ReportType type() {
        return ReportType.EQUIPMENT_HISTORY;
    }

    @Override
    public List<Column> columns() {
        return List.of(Column.text("Date", 11), Column.text("Until", 11), Column.text("Asset code", 9),
                Column.text("Equipment", 15), Column.text("Record", 10), Column.text("Number", 9),
                Column.text("Category", 11), Column.text("Status", 10), Column.text("Description", 30));
    }

    @Override
    public long count(ReportParameters parameters) {
        TimeSpan span = periods.period(parameters.from(), parameters.to()).span();
        return history.count(span.start(), span.end(), parameters.equipmentId());
    }

    @Override
    public void write(ReportParameters parameters, Consumer<List<Object>> rows) {
        ReportingPeriod period = periods.period(parameters.from(), parameters.to());
        for (TimeSpan month : MonthlyParts.of(period)) {
            List<HistoryRecord> records = history.between(month.start(), month.end(), parameters.equipmentId());
            Map<UUID, EquipmentSummary> machines = equipment.findAll(
                    records.stream().map(HistoryRecord::equipmentId).collect(Collectors.toSet()));
            for (HistoryRecord row : records) {
                EquipmentSummary machine = machines.get(row.equipmentId());
                Entry entry = row.entry();
                rows.accept(Arrays.asList(entry.at(), entry.until(), machine.assetCode(), machine.name(),
                        CellText.words(row.kind()), entry.reference(), CellText.words(entry.category()),
                        CellText.words(entry.status()), entry.title()));
            }
            // Everything read so far would otherwise stay in memory until the report is done.
            entityManager.clear();
        }
    }
}
