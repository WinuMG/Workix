package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentHistorySource;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import com.workix.identity.Permission;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** The breakdowns in an equipment's history (US-04.2), at the moment the equipment failed. */
@Component
class BreakdownHistorySource implements EquipmentHistorySource {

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
                .map(report -> new Entry(report.getId(), FailureReport.formatNumber(report.getNumber()),
                        report.getSymptoms(), report.getCategory().name(), report.getStatus().name(),
                        report.getFailedAt(), null))
                .toList();
    }
}
