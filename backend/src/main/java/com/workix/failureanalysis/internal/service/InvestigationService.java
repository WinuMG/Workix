package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.InvestigationAssigned;
import com.workix.failureanalysis.InvestigationCompleted;
import com.workix.failureanalysis.InvestigationReopened;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.failureanalysis.internal.domain.CapaAction;
import com.workix.failureanalysis.internal.domain.CapaActionRepository;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.Investigation.Why;
import com.workix.failureanalysis.internal.domain.InvestigationFinding;
import com.workix.failureanalysis.internal.domain.InvestigationRepository;
import com.workix.failureanalysis.internal.domain.InvestigationWhy;
import com.workix.failureanalysis.internal.domain.RepeatFailureAlert;
import com.workix.failureanalysis.internal.domain.RepeatFailureAlertRepository;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.error.BusinessRuleException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Failure investigations (US-10.2, US-10.3): opened automatically or by a maintenance manager, assigned to an
 * investigator with a due date, worked with findings and a 5 Whys chain, completed once the root cause is known and
 * the actions are done. The failure reports an investigation covers close only once it is complete.
 */
@Service
public class InvestigationService {

    private final InvestigationRepository investigations;
    private final CapaActionRepository actions;
    private final RepeatFailureAlertRepository alerts;
    private final FailureReportRepository reports;
    private final InvestigationRecords records;
    private final InvestigationAccess access;
    private final FailureReportService reportService;
    private final EquipmentCatalog equipment;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    InvestigationService(InvestigationRepository investigations, CapaActionRepository actions,
            RepeatFailureAlertRepository alerts, FailureReportRepository reports, InvestigationRecords records,
            InvestigationAccess access, FailureReportService reportService, EquipmentCatalog equipment,
            UserDirectory users, CurrentUserProvider currentUser, ApplicationEventPublisher events, Clock clock) {
        this.investigations = investigations;
        this.actions = actions;
        this.alerts = alerts;
        this.reports = reports;
        this.records = records;
        this.access = access;
        this.reportService = reportService;
        this.equipment = equipment;
        this.users = users;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Filters for the list; {@code null} or empty means "any".
     *
     * @param overdue {@code true}: only those past their due date and still to be done
     */
    public record InvestigationFilter(Set<InvestigationStatus> statuses, Boolean overdue, UUID equipmentId,
            UUID investigatorId) {
    }

    /** A list row: the investigation with its equipment and investigator, and today for "overdue". */
    public record ListItem(Investigation investigation, EquipmentSummary equipment, Map<UUID, UserSummary> people,
            LocalDate today) {
    }

    /**
     * One investigation with everything shown on its page.
     *
     * @param reports  the failure reports it covers, oldest first
     * @param whys     its 5 Whys chain, in order
     * @param findings its findings, oldest first
     * @param alerts   the repeat failures it was opened for
     */
    public record InvestigationView(Investigation investigation, EquipmentSummary equipment,
            List<FailureReport> reports, List<InvestigationWhy> whys, List<InvestigationFinding> findings,
            List<CapaAction> actions, List<RepeatFailureAlert> alerts, Map<UUID, UserSummary> people,
            LocalDate today) {
    }

    /**
     * @param active      still to be done
     * @param overdue     active and past the due date
     * @param dueThisWeek active and due within the next seven days
     */
    public record Summary(long active, long overdue, long dueThisWeek) {
    }

    @Transactional(readOnly = true)
    public Page<ListItem> list(InvestigationFilter filter, Pageable pageable) {
        CurrentUser user = currentUser.require();
        LocalDate today = access.today();
        Page<Investigation> page = investigations.findAll(
                InvestigationAccess.visibleTo(user).and(matching(filter, today)), pageable);
        List<Investigation> content = page.getContent();
        Map<UUID, EquipmentSummary> machines = equipment.findAll(
                content.stream().map(Investigation::getEquipmentId).collect(Collectors.toSet()));
        Map<UUID, UserSummary> people = users.findUsers(content.stream().map(Investigation::getInvestigatorId)
                .filter(id -> id != null).collect(Collectors.toSet()));
        return page.map(found -> new ListItem(found, machines.get(found.getEquipmentId()), people, today));
    }

    @Transactional(readOnly = true)
    public InvestigationView get(UUID id) {
        return view(access.loadVisible(id, currentUser.require()));
    }

    /** What the overdue panel of the maintenance manager's dashboard shows (US-10.2, 10.2.5). */
    @Transactional(readOnly = true)
    public Summary summary() {
        CurrentUser user = currentUser.require();
        LocalDate today = access.today();
        Specification<Investigation> visible = InvestigationAccess.visibleTo(user).and(active());
        return new Summary(investigations.count(visible),
                investigations.count(visible.and((root, q, cb) -> cb.lessThan(root.get("dueDate"), today))),
                investigations.count(visible.and((root, q, cb) -> cb.between(root.get("dueDate"), today,
                        today.plusDays(7)))));
    }

    /** Who an investigation can be given to: active users who can see failure analysis. */
    @Transactional(readOnly = true)
    public List<UserSummary> investigators() {
        return users.activeUsersWith(Permission.FAILURE_READ);
    }

    /**
     * A maintenance manager opens an investigation of a failure by hand, optionally assigning it at once.
     *
     * @throws BusinessRuleException {@code UNKNOWN_FAILURE_REPORT} for a report not in the organization
     */
    @Transactional
    public InvestigationView open(UUID failureReportId, UUID investigatorId, LocalDate dueDate) {
        CurrentUser user = currentUser.require();
        FailureReport report = reports.findById(failureReportId).orElseThrow(() -> new BusinessRuleException(
                FailureAnalysisErrorCode.UNKNOWN_FAILURE_REPORT,
                "Breakdown report " + failureReportId + " was not found."));
        Investigation investigation = records.openManually(report, user.userId());
        if (investigatorId != null) {
            assignTo(investigation, investigatorId, dueDate != null ? dueDate : investigation.getDueDate(), user);
        } else if (dueDate != null) {
            access.requireNotPast(dueDate);
            investigation.assignDueDate(dueDate);
        }
        investigations.flush();
        reportService.refreshStatus(report.getId(), user.userId());
        return view(investigation);
    }

    /** Gives the investigation to an investigator with a due date (US-10.2). */
    @Transactional
    public InvestigationView assign(UUID id, long version, UUID investigatorId, LocalDate dueDate) {
        CurrentUser user = currentUser.require();
        Investigation investigation = access.loadForChange(id, version, user);
        assignTo(investigation, investigatorId, dueDate, user);
        investigations.flush();
        return view(investigation);
    }

    /** Records something the investigator found. */
    @Transactional
    public InvestigationView addFinding(UUID id, String text) {
        CurrentUser user = currentUser.require();
        Investigation investigation = access.loadLocked(id, user);
        InvestigationAccess.requireInvestigatorOrManager(investigation, user, "add findings to");
        investigation.addFinding(user.userId(), text);
        investigations.flush();
        return view(investigation);
    }

    /** Saves the 5 Whys chain in order and marks its root cause (US-10.3). */
    @Transactional
    public InvestigationView saveWhys(UUID id, long version, List<Why> steps, Integer rootCauseIndex) {
        CurrentUser user = currentUser.require();
        Investigation investigation = access.loadForChange(id, version, user);
        InvestigationAccess.requireInvestigatorOrManager(investigation, user, "change the 5 Whys of");
        investigation.replaceWhys(steps, rootCauseIndex);
        investigations.flush();
        return view(investigation);
    }

    /**
     * The root cause is known and the actions are done: the investigation is complete and the failure reports it
     * covers can close (US-10.2).
     */
    @Transactional
    public InvestigationView complete(UUID id, long version, RootCauseCategory category, String summary) {
        CurrentUser user = currentUser.require();
        Investigation investigation = access.loadForChange(id, version, user);
        InvestigationAccess.requireInvestigatorOrManager(investigation, user, "complete");
        List<CapaAction> planned = actions.findByInvestigationIdOrderByCreatedAtAsc(id);
        investigation.complete(category, summary, planned.size(),
                planned.stream().allMatch(action -> action.getStatus().isDone()), user.userId(), clock.instant());
        investigations.flush();
        refreshReports(investigation.coveredReportIds(), user.userId());
        events.publishEvent(new InvestigationCompleted(UUID.randomUUID(), investigation.getOrganizationId(), id,
                investigation.getNumber(), investigation.getEquipmentId(), investigation.getCategory(),
                investigation.getRootCauseCategory(), investigation.coveredReportIds(), user.userId()));
        return view(investigation);
    }

    /** A maintenance manager reopens a completed investigation; the reports it covers cannot close again yet. */
    @Transactional
    public InvestigationView reopen(UUID id, long version, String reason) {
        CurrentUser user = currentUser.require();
        Investigation investigation = access.loadForChange(id, version, user);
        reopenBecause(investigation, requireReason(reason), null, user.userId());
        return view(investigation);
    }

    /** A maintenance manager withdraws an investigation opened by mistake. */
    @Transactional
    public InvestigationView cancel(UUID id, long version, String reason) {
        CurrentUser user = currentUser.require();
        Investigation investigation = access.loadForChange(id, version, user);
        List<UUID> covered = investigation.coveredReportIds();
        investigation.cancel(requireReason(reason), user.userId(), clock.instant());
        investigations.flush();
        refreshReports(covered, user.userId());
        return view(investigation);
    }

    /**
     * Reopens a completed investigation (by a manager, because an action did not work, or because the failure happened
     * again); the failure reports it covers go back to waiting for it. An investigation that is still to be done stays
     * as it is when an action did not work.
     *
     * @param action the action that did not work; empty for the other reasons
     * @param by     empty when the effectiveness check reopened it (US-10.6)
     */
    void reopenBecause(Investigation investigation, String reason, CapaAction action, UUID by) {
        boolean stillOpen = investigation.getStatus() != InvestigationStatus.COMPLETED;
        if (stillOpen && action != null) {
            return;
        }
        investigation.reopen();
        investigations.flush();
        refreshReports(investigation.coveredReportIds(), by);
        events.publishEvent(new InvestigationReopened(UUID.randomUUID(), investigation.getOrganizationId(),
                investigation.getId(), investigation.getNumber(), reason, action == null ? null : action.getId(),
                by));
    }

    private void assignTo(Investigation investigation, UUID investigatorId, LocalDate dueDate, CurrentUser user) {
        access.requireParticipant(investigatorId);
        access.requireNotPast(dueDate);
        boolean newInvestigator = !investigation.isInvestigator(investigatorId);
        investigation.assign(investigatorId, dueDate, clock.instant());
        if (newInvestigator) {
            investigations.flush();
            events.publishEvent(new InvestigationAssigned(UUID.randomUUID(), investigation.getOrganizationId(),
                    investigation.getId(), investigation.getNumber(), investigatorId, dueDate, user.userId()));
        }
    }

    private void refreshReports(Collection<UUID> reportIds, UUID by) {
        for (UUID reportId : reportIds) {
            reportService.refreshStatus(reportId, by);
        }
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.REASON_REQUIRED, "Give a reason.");
        }
        return reason.trim();
    }

    InvestigationView view(Investigation investigation) {
        List<FailureReport> covered = reports.findAllById(investigation.coveredReportIds()).stream()
                .sorted((a, b) -> a.getFailedAt().compareTo(b.getFailedAt())).toList();
        List<CapaAction> planned = actions.findByInvestigationIdOrderByCreatedAtAsc(investigation.getId());
        Set<UUID> people = new LinkedHashSet<>();
        people.add(investigation.getInvestigatorId());
        people.add(investigation.getOpenedBy());
        people.add(investigation.getCompletedBy());
        people.add(investigation.getCancelledBy());
        investigation.getFindings().stream().map(InvestigationFinding::getAuthorId).forEach(people::add);
        planned.forEach(action -> {
            people.add(action.getOwnerId());
            people.add(action.getDoneBy());
            people.add(action.getVerifiedBy());
        });
        people.remove(null);
        // Copied inside the transaction: the page is rendered after it ends.
        return new InvestigationView(investigation, equipment.find(investigation.getEquipmentId()).orElse(null),
                covered, List.copyOf(investigation.getWhys()), List.copyOf(investigation.getFindings()), planned,
                alerts.findByInvestigationIdOrderByCreatedAtAsc(investigation.getId()), users.findUsers(people),
                access.today());
    }

    private static Specification<Investigation> active() {
        return (root, q, cb) -> root.get("status").in(InvestigationRecords.ACTIVE);
    }

    private static Specification<Investigation> matching(InvestigationFilter filter, LocalDate today) {
        Specification<Investigation> spec = Specification.unrestricted();
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            spec = spec.and((root, q, cb) -> root.get("status").in(filter.statuses()));
        }
        if (Boolean.TRUE.equals(filter.overdue())) {
            spec = spec.and(active()).and((root, q, cb) -> cb.lessThan(root.get("dueDate"), today));
        }
        if (filter.equipmentId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("equipmentId"), filter.equipmentId()));
        }
        if (filter.investigatorId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("investigatorId"), filter.investigatorId()));
        }
        return spec;
    }
}
