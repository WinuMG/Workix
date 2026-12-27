package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.RepeatFailures;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import com.workix.failureanalysis.internal.domain.FailureReportRepository.FailureKind;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.organization.OrganizationSettingsLookup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** The unsolved repeat failures for the recommendations (US-13.1, US-13.2). */
@Service
class RepeatFailuresService implements RepeatFailures {

    private final FailureReportRepository reports;
    private final InvestigationRecords records;
    private final FailureReportService reportService;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    RepeatFailuresService(FailureReportRepository reports, InvestigationRecords records,
            FailureReportService reportService, OrganizationSettingsLookup settings, Clock clock) {
        this.reports = reports;
        this.records = records;
        this.reportService = reportService;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> equipmentIds() {
        Set<UUID> found = new LinkedHashSet<>();
        for (FailureKind kind : reports.findKindsRepeatedSince(windowStart(), settings.repeatFailureThreshold())) {
            if (!found.contains(kind.getEquipmentId())
                    && unsolved(kind.getEquipmentId(), kind.getCategory()).isPresent()) {
                found.add(kind.getEquipmentId());
            }
        }
        return found;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RepeatFailure> of(UUID equipmentId) {
        return Stream.of(FailureCategory.values()).map(category -> unsolved(equipmentId, category))
                .flatMap(Optional::stream).toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> ensureInvestigation(UUID equipmentId, FailureCategory category, UUID openedBy) {
        records.lockKind(equipmentId, category);
        RepeatFailure failure = unsolved(equipmentId, category).orElse(null);
        if (failure == null) {
            return Optional.empty();
        }
        if (failure.investigationId() != null) {
            return Optional.of(failure.investigationId());
        }
        Investigation opened = records.openForRepeatFailure(
                reports.findAllById(failure.failures().stream().map(Failure::id).toList()), openedBy);
        // The reports it covers wait for it from now on.
        opened.coveredReportIds().forEach(report -> reportService.refreshStatus(report, openedBy));
        return Optional.of(opened.getId());
    }

    private Optional<RepeatFailure> unsolved(UUID equipmentId, FailureCategory category) {
        int threshold = settings.repeatFailureThreshold();
        List<UUID> similar = reports.findSimilarSince(equipmentId, category, windowStart());
        if (similar.size() < threshold || solved(similar)) {
            return Optional.empty();
        }
        List<Failure> failures = reports.findAllById(similar).stream()
                .sorted((a, b) -> a.getFailedAt().equals(b.getFailedAt()) ? a.getId().compareTo(b.getId())
                        : a.getFailedAt().compareTo(b.getFailedAt()))
                .map(report -> new Failure(report.getId(), FailureReport.formatNumber(report.getNumber()),
                        report.getFailedAt()))
                .toList();
        return Optional.of(new RepeatFailure(equipmentId, category, failures, threshold,
                settings.repeatFailureWindowDays(), records.activeInvestigation(equipmentId, category)));
    }

    /** Whether an investigation that covers it is complete, for every one of these failures. */
    private boolean solved(Collection<UUID> failures) {
        Map<UUID, Investigations.Coverage> coverage = records.coverage(failures);
        return failures.stream().allMatch(id -> coverage.containsKey(id) && !coverage.get(id).status().isActive());
    }

    private Instant windowStart() {
        return clock.instant().minus(Duration.ofDays(settings.repeatFailureWindowDays()));
    }
}
