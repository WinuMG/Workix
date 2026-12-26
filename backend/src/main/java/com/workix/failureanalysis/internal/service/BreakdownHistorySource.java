package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentHistorySource;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import com.workix.identity.Permission;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The breakdowns in an equipment's history (US-04.2), at the moment the equipment failed. */
@Component
class BreakdownHistorySource implements EquipmentHistorySource {

    /** Stands in for "no equipment chosen": PostgreSQL cannot tell the type of a bare null parameter. */
    private static final UUID NONE = new UUID(0, 0);

    private final FailureReportRepository reports;

    BreakdownHistorySource(FailureReportRepository reports) {
        this.reports = reports;
    }

    @Override
    public Kind kind() {
        return Kind.BREAKDOWN;
    }

    @Override
    public Permission readPermission() {
        return Permission.FAILURE_READ;
    }

    @Override
    @Transactional(readOnly = true)
    public long count(UUID equipmentId) {
        return reports.countByEquipmentId(equipmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Entry> newest(UUID equipmentId, int limit) {
        return reports.findByEquipmentIdOrderByFailedAtDescIdDesc(equipmentId, Limit.of(limit)).stream()
                .map(BreakdownHistorySource::entry)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countBetween(Instant from, Instant to, UUID equipmentId) {
        return reports.countBetween(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentEntry> between(Instant from, Instant to, UUID equipmentId) {
        return reports.findBetween(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId).stream()
                .map(report -> new EquipmentEntry(report.getEquipmentId(), entry(report)))
                .toList();
    }

    private static Entry entry(FailureReport report) {
        return new Entry(report.getId(), FailureReport.formatNumber(report.getNumber()), report.getSymptoms(),
                report.getCategory().name(), report.getStatus().name(), report.getFailedAt(), null);
    }
}
