package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.InvestigationTrigger;
import com.workix.failureanalysis.RepeatFailureDetected;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.InvestigationFailureRepository;
import com.workix.failureanalysis.internal.domain.InvestigationRepository;
import com.workix.failureanalysis.internal.domain.RepeatFailureAlert;
import com.workix.failureanalysis.internal.domain.RepeatFailureAlertRepository;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.ConflictException;
import com.workix.shared.tenant.TenantContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Opens investigations and answers which investigation covers a failure report (US-10.1, US-10.2).
 * <p>
 * One investigation per kind of failure (equipment and category) is open at a time: a failure of a kind that is being
 * investigated joins that investigation instead of raising another alert. Deciding this is done under an advisory lock
 * per kind, so two reports at the same moment cannot both open one.
 */
@Component
class InvestigationRecords implements Investigations, EquipmentInvestigations {

    /** How long an investigation the system opens has, from the day of the failure or the accepted recommendation. */
    static final int DAYS_TO_INVESTIGATE = 14;

    static final Set<InvestigationStatus> ACTIVE = EnumSet.of(InvestigationStatus.OPEN,
            InvestigationStatus.IN_PROGRESS);

    private final InvestigationRepository investigations;
    private final InvestigationFailureRepository covered;
    private final FailureReportRepository reports;
    private final RepeatFailureAlertRepository alerts;
    private final OrganizationSettingsLookup settings;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    InvestigationRecords(InvestigationRepository investigations, InvestigationFailureRepository covered,
            FailureReportRepository reports, RepeatFailureAlertRepository alerts, OrganizationSettingsLookup settings,
            ApplicationEventPublisher events, Clock clock) {
        this.investigations = investigations;
        this.covered = covered;
        this.reports = reports;
        this.alerts = alerts;
        this.settings = settings;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Coverage> coverage(Collection<UUID> failureReportIds) {
        if (failureReportIds.isEmpty()) {
            return Map.of();
        }
        return covered.findCoverage(failureReportIds).stream().collect(Collectors.toMap(
                InvestigationFailureRepository.Coverage::getFailureReportId,
                found -> new Coverage(found.getInvestigationId(), found.getNumber(), found.getStatus())));
    }

    /**
     * Counts the failures of the same kind in the organization's window, the last {@code repeatFailureWindowDays}
     * days, this one included, and raises a repeat failure when they reach the limit (US-10.1). The investigation it
     * opens covers every counted failure that no other investigation covers.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reportFiled(FailureReport report) {
        lockKind(report);
        Investigation active = activeOfKind(report);
        if (active != null) {
            active.cover(report.getId());
            investigations.flush();
            return;
        }
        int threshold = settings.repeatFailureThreshold();
        int windowDays = settings.repeatFailureWindowDays();
        List<UUID> similar = reports.findSimilarSince(report.getEquipmentId(), report.getCategory(),
                clock.instant().minus(Duration.ofDays(windowDays)));
        if (similar.size() >= threshold) {
            raiseRepeatFailure(report, similar, threshold, windowDays, null);
        } else if (report.requiresInvestigation()) {
            investigations.saveAndFlush(newInvestigation(report, InvestigationTrigger.SEVERITY, null));
        }
    }

    /** The caller holds the lock of the kind; {@code report} is one of {@code similar} that nothing covers yet. */
    private Investigation raiseRepeatFailure(FailureReport report, List<UUID> similar, int threshold, int windowDays,
            UUID openedBy) {
        Investigation investigation = newInvestigation(report, InvestigationTrigger.REPEAT_FAILURE, openedBy);
        Set<UUID> elsewhere = coverage(similar).keySet();
        similar.stream().filter(id -> !elsewhere.contains(id)).forEach(investigation::cover);
        investigations.saveAndFlush(investigation);
        alerts.save(new RepeatFailureAlert(report, investigation, similar.size(), threshold, windowDays));
        events.publishEvent(new RepeatFailureDetected(UUID.randomUUID(), report.getOrganizationId(),
                investigation.getId(), report.getId(), report.getEquipmentId(), report.getCategory(),
                similar.size(), threshold, windowDays));
        return investigation;
    }

    /**
     * Someone accepted the recommendation to investigate a repeat failure that has no investigation (US-13.2), for
     * example because the limit was lowered after the failures were reported. The caller holds the lock of the kind.
     *
     * @param failures every failure of the kind in the window, at least one of them covered by no investigation
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Investigation openForRepeatFailure(List<FailureReport> failures, UUID openedBy) {
        List<UUID> similar = failures.stream().map(FailureReport::getId).toList();
        Set<UUID> elsewhere = coverage(similar).keySet();
        FailureReport latest = failures.stream().filter(report -> !elsewhere.contains(report.getId()))
                .max(Comparator.comparing(FailureReport::getFailedAt)).orElseThrow();
        return raiseRepeatFailure(latest, similar, settings.repeatFailureThreshold(),
                settings.repeatFailureWindowDays(), openedBy);
    }

    /**
     * A report that now requires an investigation and has none gets one; a severity investigation that was opened for
     * this report alone is withdrawn when the corrected ratings no longer require it.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void ratingsChanged(FailureReport report) {
        if (!report.requiresInvestigation()) {
            Coverage coverage = coverage(List.of(report.getId())).get(report.getId());
            if (coverage != null && coverage.status().isActive()) {
                investigations.findLockedById(coverage.investigationId()).ifPresent(investigation -> {
                    if (investigation.withdrawAsNotRequired(report.getAssessmentConfirmedBy(), clock.instant())) {
                        investigations.flush();
                    }
                });
            }
            return;
        }
        if (covered.existsByFailureReportId(report.getId())) {
            return;
        }
        lockKind(report);
        Investigation active = activeOfKind(report);
        if (active != null) {
            active.cover(report.getId());
            investigations.flush();
        } else {
            investigations.saveAndFlush(newInvestigation(report, InvestigationTrigger.SEVERITY, null));
        }
    }

    /**
     * A maintenance manager opens an investigation of a failure by hand (US-10.2).
     *
     * @throws ConflictException {@code ALREADY_INVESTIGATED} when an investigation already covers the report
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Investigation openManually(FailureReport report, UUID by) {
        lockKind(report);
        if (covered.existsByFailureReportId(report.getId())) {
            Coverage existing = coverage(List.of(report.getId())).get(report.getId());
            throw new ConflictException(FailureAnalysisErrorCode.ALREADY_INVESTIGATED,
                    FailureReport.formatNumber(report.getNumber()) + " is already covered by "
                            + Investigation.formatNumber(existing.number()) + ".");
        }
        return investigations.saveAndFlush(newInvestigation(report, InvestigationTrigger.MANUAL, by));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID open(UUID equipmentId, String subject, UUID recommendationId, UUID openedBy) {
        reports.lockUntilCommit("investigation_number:" + organization());
        LocalDate today = LocalDate.ofInstant(clock.instant(), settings.timeZone());
        return investigations.saveAndFlush(Investigation.forRecommendation(investigations.findHighestNumber() + 1,
                equipmentId, subject, recommendationId, today.plusDays(DAYS_TO_INVESTIGATE), openedBy)).getId();
    }

    /** All counted failures of one kind are decided one after the other. */
    private void lockKind(FailureReport report) {
        lockKind(report.getEquipmentId(), report.getCategory());
    }

    void lockKind(UUID equipmentId, FailureCategory category) {
        reports.lockUntilCommit("investigation:" + organization() + ":" + equipmentId + ":" + category);
    }

    private Investigation activeOfKind(FailureReport report) {
        return activeOfKind(report.getEquipmentId(), report.getCategory()).orElse(null);
    }

    private Optional<Investigation> activeOfKind(UUID equipmentId, FailureCategory category) {
        return investigations.findFirstByEquipmentIdAndCategoryAndStatusInOrderByCreatedAtAsc(equipmentId, category,
                ACTIVE);
    }

    /** The investigation of this kind of failure being worked on, or {@code null}. */
    UUID activeInvestigation(UUID equipmentId, FailureCategory category) {
        return activeOfKind(equipmentId, category).map(Investigation::getId).orElse(null);
    }

    private Investigation newInvestigation(FailureReport report, InvestigationTrigger trigger, UUID openedBy) {
        reports.lockUntilCommit("investigation_number:" + organization());
        LocalDate failedOn = LocalDate.ofInstant(report.getFailedAt(), settings.timeZone());
        return new Investigation(investigations.findHighestNumber() + 1, report, trigger,
                failedOn.plusDays(DAYS_TO_INVESTIGATE), openedBy);
    }

    private static String organization() {
        return TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("Investigations need an organization scope"))
                .toString();
    }
}
