package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.EquipmentFailures;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class EquipmentFailuresService implements EquipmentFailures {

    private final FailureReportRepository reports;

    EquipmentFailuresService(FailureReportRepository reports) {
        this.reports = reports;
    }

    @Override
    @Transactional(readOnly = true)
    public List<FailureSummary> between(UUID equipmentId, Instant from, Instant to) {
        return reports.findBetween(from, to, false, equipmentId).stream().map(EquipmentFailuresService::summary)
                .sorted(Comparator.comparing(FailureSummary::failedAt).reversed()).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, FailureSummary> findAll(Collection<UUID> failureReportIds) {
        return failureReportIds.isEmpty() ? Map.of() : reports.findAllById(failureReportIds).stream()
                .map(EquipmentFailuresService::summary)
                .collect(Collectors.toMap(FailureSummary::id, Function.identity()));
    }

    private static FailureSummary summary(FailureReport report) {
        return new FailureSummary(report.getId(), FailureReport.formatNumber(report.getNumber()),
                report.getCategory(), report.getFailedAt(), report.isEquipmentStopped());
    }
}
