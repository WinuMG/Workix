package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.EffectivenessOutcome;
import com.workix.failureanalysis.InvestigationEffectivenessChecked;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.internal.domain.EffectivenessCheck;
import com.workix.failureanalysis.internal.domain.EffectivenessCheckRepository;
import com.workix.failureanalysis.internal.domain.EffectivenessCheckRepository.Due;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.InvestigationRepository;
import com.workix.failureanalysis.internal.domain.VerificationWindow;
import com.workix.identity.CurrentUserProvider;
import com.workix.organization.OrganizationSettingsLookup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Did the investigation solve the problem (US-10.6)? From 30 days after its completion each investigation is checked
 * for a similar failure since then: the same equipment and category, and the same component when both name one. The
 * first one found reopens the investigation and is linked to it; when day 90 ends without one, the check has passed.
 * <p>
 * Safe to run again: a completion that has its result is not checked again. Call {@link #checkDue()} inside the
 * organization's scope.
 */
@Service
public class EffectivenessService {

    private static final Logger log = LoggerFactory.getLogger(EffectivenessService.class);

    private final EffectivenessCheckRepository checks;
    private final InvestigationRepository investigations;
    private final FailureReportRepository reports;
    private final InvestigationRecords records;
    private final InvestigationService investigationService;
    private final InvestigationAccess access;
    private final CurrentUserProvider currentUser;
    private final OrganizationSettingsLookup settings;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;

    EffectivenessService(EffectivenessCheckRepository checks, InvestigationRepository investigations,
            FailureReportRepository reports, InvestigationRecords records, InvestigationService investigationService,
            InvestigationAccess access, CurrentUserProvider currentUser, OrganizationSettingsLookup settings,
            ApplicationEventPublisher events, PlatformTransactionManager transactionManager) {
        this.checks = checks;
        this.investigations = investigations;
        this.reports = reports;
        this.records = records;
        this.investigationService = investigationService;
        this.access = access;
        this.currentUser = currentUser;
        this.settings = settings;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * Where an investigation stands.
     *
     * @param window   the window running now or, once it passed, the one that was checked; empty while the
     *                 investigation is not complete, or when a recommendation led to it: then the recommendation is
     *                 reviewed instead
     * @param checks   the results so far, latest first
     * @param failures the similar failures the checks found, by id
     */
    public record EffectivenessView(VerificationWindow window, boolean passed, List<EffectivenessCheck> checks,
            Map<UUID, FailureReport> failures) {
    }

    @Transactional(readOnly = true)
    public EffectivenessView get(UUID investigationId) {
        Investigation investigation = access.loadVisible(investigationId, currentUser.require());
        List<EffectivenessCheck> results = checks.findByInvestigationIdOrderByRoundDesc(investigationId);
        Map<UUID, FailureReport> failures = reports.findAllById(results.stream()
                        .map(EffectivenessCheck::getFailureReportId).filter(id -> id != null).toList()).stream()
                .collect(Collectors.toMap(FailureReport::getId, Function.identity()));
        if (investigation.getStatus() != InvestigationStatus.COMPLETED || investigation.getCategory() == null) {
            return new EffectivenessView(null, false, results, failures);
        }
        boolean passed = !results.isEmpty() && results.getFirst().getRound() == investigation.getReopenedCount();
        return new EffectivenessView(windowOf(investigation), passed, results, failures);
    }

    /**
     * Checks every investigation of the organization that is due. Each has its own transaction, so one that fails is
     * logged and tried again on the next run without holding up the others.
     *
     * @return how many got a result
     */
    public int checkDue() {
        ZoneId zone = settings.timeZone();
        List<Due> due = checks.findDue(VerificationWindow.completedBefore(access.today(), zone));
        int answered = 0;
        for (Due investigation : due) {
            try {
                if (Boolean.TRUE.equals(transactions.execute(status -> check(investigation)))) {
                    answered++;
                }
            } catch (RuntimeException e) {
                log.error("The effectiveness of {} could not be checked; it is tried again on the next run.",
                        Investigation.formatNumber(investigation.getNumber()), e);
            }
        }
        return answered;
    }

    /** @return {@code false} while the window is still open without a similar failure */
    private boolean check(Due due) {
        // The kind of failure first, then the investigation: the order in which reporting a breakdown takes them.
        records.lockKind(due.getEquipmentId(), due.getCategory());
        Investigation investigation = investigations.findLockedById(due.getId()).orElseThrow();
        if (investigation.getStatus() != InvestigationStatus.COMPLETED
                || checks.existsByInvestigationIdAndRound(due.getId(), investigation.getReopenedCount())) {
            return false;
        }
        VerificationWindow window = windowOf(investigation);
        List<FailureReport> similar = similarFailures(investigation, window);
        if (!similar.isEmpty()) {
            recurred(investigation, similar);
            return true;
        }
        if (!window.hasPassed(access.today())) {
            return false;
        }
        checks.saveAndFlush(EffectivenessCheck.passed(investigation));
        announce(investigation, EffectivenessOutcome.EFFECTIVE, null);
        return true;
    }

    /**
     * Reopens the investigation with a new due date and takes the similar failures under it, so they cannot close
     * until it is complete again. A failure that another investigation already covers stays there; the result links it
     * all the same.
     */
    private void recurred(Investigation investigation, List<FailureReport> similar) {
        FailureReport first = similar.getFirst();
        checks.saveAndFlush(EffectivenessCheck.recurred(investigation, first));
        Set<UUID> elsewhere = records.coverage(similar.stream().map(FailureReport::getId).toList()).keySet();
        similar.stream().map(FailureReport::getId).filter(id -> !elsewhere.contains(id))
                .forEach(investigation::cover);
        investigationService.reopenBecause(investigation, "Similar failure after completion: "
                + FailureReport.formatNumber(first.getNumber()) + ".", null, null);
        investigation.assignDueDate(access.today().plusDays(InvestigationRecords.DAYS_TO_INVESTIGATE));
        investigations.flush();
        announce(investigation, EffectivenessOutcome.RECURRED, first.getId());
    }

    /** Failures of the same kind and part after the completion and before the window ends, oldest first. */
    private List<FailureReport> similarFailures(Investigation investigation, VerificationWindow window) {
        List<FailureReport> investigated = reports.findAllById(investigation.coveredReportIds());
        return reports.findSimilarBetween(investigation.getEquipmentId(), investigation.getCategory(),
                        investigation.getCompletedAt(), window.endsAt()).stream()
                .filter(failure -> VerificationWindow.concernsSamePart(failure, investigated)).toList();
    }

    private void announce(Investigation investigation, EffectivenessOutcome outcome, UUID failureReportId) {
        events.publishEvent(new InvestigationEffectivenessChecked(UUID.randomUUID(),
                investigation.getOrganizationId(), investigation.getId(), investigation.getNumber(), outcome,
                failureReportId));
    }

    private VerificationWindow windowOf(Investigation investigation) {
        return new VerificationWindow(investigation.getCompletedAt(), settings.timeZone());
    }
}
