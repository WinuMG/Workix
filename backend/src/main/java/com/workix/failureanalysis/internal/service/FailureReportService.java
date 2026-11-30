package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.ComponentSummary;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReported;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReport.Ratings;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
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
 * the priority when they change.
 */
@Service
public class FailureReportService {

    /** Clocks of tablets and the server drift a little; a failure time this far ahead still counts as now. */
    private static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(5);

    private final FailureReportRepository reports;
    private final EquipmentCatalog equipment;
    private final WorkOrderIntake intake;
    private final WorkOrderDirectory workOrders;
    private final PriorityEngine priorityEngine;
    private final OrganizationSettingsLookup settings;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    FailureReportService(FailureReportRepository reports, EquipmentCatalog equipment, WorkOrderIntake intake,
            WorkOrderDirectory workOrders, PriorityEngine priorityEngine, OrganizationSettingsLookup settings,
            UserDirectory users, CurrentUserProvider currentUser, ApplicationEventPublisher events, Clock clock) {
        this.reports = reports;
        this.equipment = equipment;
        this.intake = intake;
        this.workOrders = workOrders;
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

    /**
     * A report with what it refers to.
     *
     * @param equipment {@code null} only if the equipment can no longer be found
     * @param workOrder its corrective work order
     */
    public record ReportView(FailureReport report, EquipmentSummary equipment, ComponentSummary component,
            WorkOrderSummary workOrder, Map<UUID, UserSummary> people) {
    }

    @Transactional(readOnly = true)
    public Page<ReportView> list(Pageable pageable) {
        Page<FailureReport> page = reports.findAll(pageable);
        List<FailureReport> content = page.getContent();
        Map<UUID, EquipmentSummary> equipmentById =
                equipment.findAll(content.stream().map(FailureReport::getEquipmentId).toList());
        Map<UUID, WorkOrderSummary> ordersById = workOrders.findAll(
                content.stream().map(FailureReport::getWorkOrderId).filter(Objects::nonNull).toList());
        Map<UUID, UserSummary> reporters =
                users.findUsers(content.stream().map(FailureReport::getReportedBy).toList());
        return page.map(report -> new ReportView(report, equipmentById.get(report.getEquipmentId()), null,
                ordersById.get(report.getWorkOrderId()), reporters));
    }

    @Transactional(readOnly = true)
    public ReportView get(UUID id) {
        return view(load(id));
    }

    /**
     * Saves the report, creates its corrective work order with the priority calculated from the equipment's
     * criticality, the reported ratings and the urgency (5 when the equipment stopped, 3 when it still runs), stores
     * the calculation and announces {@link FailureReported}.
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
     * stored.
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
        }
        return view(report);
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
        return new ReportView(report, equipment.find(report.getEquipmentId()).orElse(null),
                equipment.findComponent(report.getComponentId()).orElse(null),
                workOrders.find(report.getWorkOrderId()).orElse(null), users.findUsers(people));
    }
}
