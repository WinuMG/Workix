package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.ComponentSummary;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReportStatus;
import com.workix.failureanalysis.FailureReportStatusChanged;
import com.workix.failureanalysis.FailureReported;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReport.Ratings;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import com.workix.failureanalysis.internal.domain.InvestigationState;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityFactors;
import com.workix.priority.Urgency;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.tenant.TenantContext;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderIntake;
import com.workix.workorder.WorkOrderIntake.BreakdownOrder;
import com.workix.workorder.WorkOrderType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Breakdown reports (US-06.1, FR-05). Reporting one creates its corrective work order with the priority calculated
 * (FR-07), all in one transaction; the maintenance manager then confirms or corrects the ratings, which recalculates
 * the priority when they change. From then on the report's status follows the work order (US-06.3).
 */
@Service
public class FailureReportService {

    /** Clocks of tablets and the server drift a little; a failure time this far ahead still counts as now. */
    private static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(5);

    private final FailureReportRepository reports;
    private final EquipmentCatalog equipment;
    private final WorkOrderIntake intake;
    private final WorkOrderDirectory workOrders;
    private final Investigations investigations;
    private final PriorityEngine priorityEngine;
    private final OrganizationSettingsLookup settings;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    FailureReportService(FailureReportRepository reports, EquipmentCatalog equipment, WorkOrderIntake intake,
            WorkOrderDirectory workOrders, Investigations investigations, PriorityEngine priorityEngine,
            OrganizationSettingsLookup settings, UserDirectory users, CurrentUserProvider currentUser, ApplicationEventPublisher events, Clock clock) {
        this.reports = reports;
        this.equipment = equipment;
        this.intake = intake;
        this.workOrders = workOrders;
        this.investigations = investigations;
        this.priorityEngine = priorityEngine;
        this.settings = settings;
        this.users = users;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /** What the reporter entered. */
    public record ReportInput(UUID equipmentId, UUID componentId, Instant failedAt, String symptoms,
            boolean equipmentStopped, FailureCategory category, Ratings ratings) {
    }

    /** Filters for the list; empty or {@code null} means "any". */
    public record ReportFilter(Set<FailureReportStatus> statuses, Set<FailureCategory> categories,
            UUID equipmentId) {
    }

    /**
     * A report with what it refers to.
     *
     * @param equipment     {@code null} only if the equipment can no longer be found
     * @param workOrder     its corrective work order
     * @param investigation whether an investigation still keeps the report from closing
     * @param coverage      the investigation covering the report; {@code null} when none does
     */
    public record ReportView(FailureReport report, EquipmentSummary equipment, ComponentSummary component,
            WorkOrderSummary workOrder, InvestigationState investigation, Investigations.Coverage coverage,
            Map<UUID, UserSummary> people) {
    }

    @Transactional(readOnly = true)
    public Page<ReportView> list(ReportFilter filter, Pageable pageable) {
        Page<FailureReport> page = reports.findAll(matching(filter), pageable);
        List<FailureReport> content = page.getContent();
        Map<UUID, EquipmentSummary> equipmentById =
                equipment.findAll(content.stream().map(FailureReport::getEquipmentId).toList());
        Map<UUID, WorkOrderSummary> ordersById = workOrders.findAll(
                content.stream().map(FailureReport::getWorkOrderId).filter(Objects::nonNull).toList());
        Map<UUID, UserSummary> reporters =
                users.findUsers(content.stream().map(FailureReport::getReportedBy).toList());
        Map<UUID, Investigations.Coverage> coverage =
                investigations.coverage(content.stream().map(FailureReport::getId).toList());
        return page.map(report -> new ReportView(report, equipmentById.get(report.getEquipmentId()), null,
                ordersById.get(report.getWorkOrderId()), investigation(report, coverage.get(report.getId())),
                coverage.get(report.getId()), reporters));
    }

    @Transactional(readOnly = true)
    public ReportView get(UUID id) {
        return view(load(id));
    }

    /**
     * Saves the report, creates its corrective work order with the priority calculated from the equipment's
     * criticality, the reported ratings and the urgency (5 when the equipment stopped, 3 when it still runs), stores
     * the calculation and announces {@link FailureReported}. A report that needs an investigation gets one, or joins
     * the open investigation of the same kind of failure (US-10.1, US-10.2).
     */
    @Transactional
    public ReportView report(ReportInput input) {
        CurrentUser user = currentUser.require();
        EquipmentSummary machine = equipment.find(input.equipmentId()).orElseThrow(() -> new BusinessRuleException(
                FailureAnalysisErrorCode.UNKNOWN_EQUIPMENT, "Equipment " + input.equipmentId() + " was not found."));
        if (machine.retired()) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.EQUIPMENT_RETIRED,
                    "Equipment " + machine.assetCode() + " is retired; breakdowns cannot be reported on it.");
        }
        requireComponent(input.componentId(), machine);
        if (input.failedAt().isAfter(clock.instant().plus(CLOCK_TOLERANCE))) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.FAILURE_TIME_IN_FUTURE,
                    "The failure time cannot be in the future.");
        }
        FailureReport report = reports.saveAndFlush(new FailureReport(nextNumber(), machine.id(),
                input.componentId(), input.failedAt(), input.symptoms(), input.equipmentStopped(), input.category(),
                input.ratings(), user.userId()));

        PriorityFactors factors = factors(machine, report);
        PriorityCalculation calculation = priorityEngine.calculate(factors);
        UUID workOrderId = intake.createCorrective(new BreakdownOrder(report.getId(), machine.id(),
                title(report, machine), description(report), calculation.priority()));
        report.linkWorkOrder(workOrderId);
        reports.flush();
        priorityEngine.assessWorkOrder(workOrderId, factors, AssessmentCause.WORK_ORDER_CREATED);
        investigations.reportFiled(report);

        Ratings reported = report.reportedRatings();
        events.publishEvent(new FailureReported(UUID.randomUUID(), report.getOrganizationId(), report.getId(),
                report.getNumber(), machine.id(), report.getComponentId(), report.getCategory(), reported.severity(),
                reported.productionImpact(), reported.safetyRisk(), report.isEquipmentStopped(),
                report.getFailedAt(), workOrderId, user.userId()));
        return view(report);
    }

    /**
     * The maintenance manager confirms or corrects severity, production impact and safety risk (US-06.1, 06.1.5).
     * A change recalculates the work order's priority; a finished order keeps its priority, but the calculation is
     * stored. Ratings also decide whether an investigation is required, so the report's status is checked again.
     *
     * @throws com.workix.shared.error.StaleVersionException when {@code version} is not the current one
     */
    @Transactional
    public ReportView assess(UUID id, long version, Ratings ratings) {
        CurrentUser user = currentUser.require();
        FailureReport report = load(id);
        report.checkVersion(version);
        boolean changed = report.assess(ratings, user.userId(), clock.instant());
        reports.flush();
        if (changed && report.getWorkOrderId() != null) {
            EquipmentSummary machine = equipment.find(report.getEquipmentId()).orElseThrow(
                    () -> NotFoundException.of("Equipment", report.getEquipmentId()));
            priorityEngine.assessWorkOrder(report.getWorkOrderId(), factors(machine, report),
                    AssessmentCause.ASSESSMENT_CORRECTED);
            investigations.ratingsChanged(report);
            updateStatus(report, user.userId());
        }
        return view(report);
    }

    /**
     * The corrective work order moved on: its report follows (US-06.3). Reads the order's current status instead of
     * the one in the event, under a lock on the report, so events that arrive twice or in another order still end in
     * the right status. Work orders without a failure report change nothing.
     *
     * @param changedBy who changed the work order; {@code null} for the system
     */
    @Transactional
    public void followWorkOrder(UUID workOrderId, UUID changedBy) {
        reports.findLockedByWorkOrderId(workOrderId).ifPresent(report -> updateStatus(report, changedBy));
    }

    /**
     * An investigation covering the report was completed, reopened, opened or cancelled (US-10.2): the report moves to
     * the status that now fits, for example from RESOLVED to CLOSED. Locks the report like {@link #followWorkOrder}.
     *
     * @param changedBy who changed the investigation
     */
    @Transactional
    public void refreshStatus(UUID reportId, UUID changedBy) {
        reports.findLockedById(reportId).ifPresent(report -> updateStatus(report, changedBy));
    }

    private void updateStatus(FailureReport report, UUID changedBy) {
        WorkOrderSummary order = workOrders.find(report.getWorkOrderId()).orElse(null);
        if (order == null) {
            return;
        }
        FailureReportStatus previous = report.getStatus();
        if (report.follow(order.status(), investigation(report))) {
            reports.flush();
            events.publishEvent(new FailureReportStatusChanged(UUID.randomUUID(), report.getOrganizationId(),
                    report.getId(), report.getNumber(), previous, report.getStatus(), order.id(), changedBy));
        }
    }

    private InvestigationState investigation(FailureReport report) {
        return investigation(report, investigations.coverage(List.of(report.getId())).get(report.getId()));
    }

    /**
     * An investigation that covers the report and is still to be done keeps it from closing, whatever started it
     * (US-10.2); a required one that does not exist yet does too (FR-05).
     */
    private static InvestigationState investigation(FailureReport report, Investigations.Coverage coverage) {
        if (coverage != null && coverage.status().isActive()) {
            return InvestigationState.OPEN;
        }
        if (coverage != null && coverage.status() == InvestigationStatus.COMPLETED) {
            return InvestigationState.COMPLETE;
        }
        return report.requiresInvestigation() ? InvestigationState.OPEN : InvestigationState.NOT_REQUIRED;
    }

    private static Specification<FailureReport> matching(ReportFilter filter) {
        Specification<FailureReport> spec = Specification.unrestricted();
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("status").in(filter.statuses()));
        }
        if (filter.categories() != null && !filter.categories().isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("category").in(filter.categories()));
        }
        if (filter.equipmentId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("equipmentId"), filter.equipmentId()));
        }
        return spec;
    }

    private FailureReport load(UUID id) {
        return reports.findById(id).orElseThrow(() -> NotFoundException.of("Failure report", id));
    }

    /** FR-07: C from the equipment, S, I and R from the report; U for corrective work (stopped 5, running 3). */
    private PriorityFactors factors(EquipmentSummary machine, FailureReport report) {
        Ratings ratings = report.ratings();
        LocalDate today = LocalDate.ofInstant(clock.instant(), settings.timeZone());
        return new PriorityFactors(machine.criticality().priorityRating(), ratings.severity(),
                ratings.productionImpact(), ratings.safetyRisk(),
                Urgency.rating(WorkOrderType.CORRECTIVE, null, report.isEquipmentStopped(), today));
    }

    /** The component, if named, must be an active component of that equipment. */
    private void requireComponent(UUID componentId, EquipmentSummary machine) {
        if (componentId == null) {
            return;
        }
        ComponentSummary component = equipment.findComponent(componentId)
                .filter(found -> found.equipmentId().equals(machine.id()))
                .orElseThrow(() -> new BusinessRuleException(FailureAnalysisErrorCode.UNKNOWN_COMPONENT,
                        "Component " + componentId + " is not part of " + machine.assetCode() + "."));
        if (!component.active()) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.COMPONENT_INACTIVE,
                    "The component '" + component.name() + "' is deactivated.");
        }
    }

    /** Numbers are per organization, so they are taken under a lock until the report is saved. */
    private long nextNumber() {
        String organization = TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("Failure reports need an organization scope"))
                .toString();
        reports.lockUntilCommit("failure_report_number:" + organization);
        return reports.findHighestNumber() + 1;
    }

    /** For example "Mechanical breakdown on PRS-01: Loud knocking from the gearbox". */
    private static String title(FailureReport report, EquipmentSummary machine) {
        String title = report.getCategory().label() + " breakdown on " + machine.assetCode() + ": "
                + report.getSymptoms().lines().findFirst().orElse("").strip();
        return title.length() <= 200 ? title : title.substring(0, 199) + "…";
    }

    private static String description(FailureReport report) {
        String text = "Reported as " + FailureReport.formatNumber(report.getNumber()) + ". "
                + (report.isEquipmentStopped() ? "The equipment stopped." : "The equipment is still running.")
                + "\n\n" + report.getSymptoms();
        return text.length() <= 2000 ? text : text.substring(0, 1999) + "…";
    }

    private ReportView view(FailureReport report) {
        Set<UUID> people = new LinkedHashSet<>();
        people.add(report.getReportedBy());
        people.add(report.getAssessmentConfirmedBy());
        people.remove(null);
        Investigations.Coverage coverage = investigations.coverage(List.of(report.getId())).get(report.getId());
        return new ReportView(report, equipment.find(report.getEquipmentId()).orElse(null),
                equipment.findComponent(report.getComponentId()).orElse(null),
                workOrders.find(report.getWorkOrderId()).orElse(null), investigation(report, coverage), coverage,
                users.findUsers(people));
    }
}
