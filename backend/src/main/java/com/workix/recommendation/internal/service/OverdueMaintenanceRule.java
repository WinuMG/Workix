package com.workix.recommendation.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.maintenance.OverdueSchedules;
import com.workix.maintenance.OverdueSchedules.OverdueSchedule;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.Evidence.RecordType;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import com.workix.recommendation.internal.domain.ReviewPeriods;
import com.workix.recommendation.internal.domain.ReviewPeriods.Days;
import com.workix.workorder.WorkOrderFigures;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * PM_OVERDUE (FR-10): preventive maintenance of the equipment is overdue (due date plus grace period) by more than the
 * organization's number of days, 3 by default. Accepting it leads to the work order of every overdue schedule: the one
 * that already exists, or a new one when there is none.
 */
@Component
class OverdueMaintenanceRule implements RuleCheck {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final OverdueSchedules schedules;
    private final WorkOrderFigures orders;
    private final EquipmentCatalog equipment;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    OverdueMaintenanceRule(OverdueSchedules schedules, WorkOrderFigures orders, EquipmentCatalog equipment,
            OrganizationSettingsLookup settings, Clock clock) {
        this.schedules = schedules;
        this.orders = orders;
        this.equipment = equipment;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    public RecommendationRule rule() {
        return RecommendationRule.PM_OVERDUE;
    }

    @Override
    public Collection<UUID> candidates() {
        return schedules.overdueBy(today(), threshold()).stream().map(OverdueSchedule::equipmentId)
                .collect(Collectors.toSet());
    }

    @Override
    public Optional<Finding> check(UUID equipmentId) {
        int days = threshold();
        List<OverdueSchedule> overdue = schedules.overdueBy(today(), days, equipmentId);
        if (overdue.isEmpty()) {
            return Optional.empty();
        }
        return equipment.find(equipmentId).filter(machine -> !machine.retired())
                .map(machine -> new Finding(Finding.priority(rule(), machine.criticality()), summary(overdue),
                        evidence(overdue, days)));
    }

    private static String summary(List<OverdueSchedule> overdue) {
        OverdueSchedule worst = overdue.getFirst();
        String days = worst.daysOverdue() + " days";
        return overdue.size() == 1 ? worst.title() + " is " + days + " overdue."
                : overdue.size() + " preventive maintenance jobs are overdue, " + worst.title() + " by " + days + ".";
    }

    private static Evidence evidence(List<OverdueSchedule> overdue, int days) {
        return new Evidence(
                List.of(Metric.of("Longest overdue", overdue.getFirst().daysOverdue(), "days"),
                        Metric.of("Overdue schedules", overdue.size(), null)),
                List.of(Metric.of("Overdue by more than", days, "days")),
                overdue.stream().map(schedule -> new LinkedRecord(RecordType.MAINTENANCE_SCHEDULE,
                        schedule.scheduleId(), schedule.title(),
                        "Due on " + DAY.format(schedule.dueDate())
                                + (schedule.workOrderId() == null ? ", no work order yet" : ""), null)).toList());
    }

    @Override
    public List<Work> startWork(UUID equipmentId, Acceptance acceptance) {
        LocalDate today = today();
        return schedules.overdueBy(today, threshold(), equipmentId).stream()
                .map(schedule -> schedules.ensureWorkOrder(schedule.scheduleId(), today))
                .flatMap(Optional::stream).map(id -> new Work(ActionType.WORK_ORDER, id)).toList();
    }

    /** How late the preventive work that fell due in each period was done; work done in time counts as 0 days. */
    @Override
    public Comparison compare(UUID equipmentId, ReviewPeriods periods) {
        String measure = "Preventive maintenance done late, on average";
        List<Long> before = daysLate(equipmentId, periods.before());
        List<Long> after = daysLate(equipmentId, periods.after());
        return before.isEmpty() || after.isEmpty()
                ? Comparison.notMeasured(measure, "No preventive work order was due in "
                        + (after.isEmpty() ? "the period after." : "the period before."))
                : Comparison.lowerIsBetter(measure, "days", Figures.average(before), Figures.average(after));
    }

    private List<Long> daysLate(UUID equipmentId, Days days) {
        return orders.preventiveDueByEquipment(days.from(), days.to()).getOrDefault(equipmentId, List.of()).stream()
                .map(order -> Math.max(0, ChronoUnit.DAYS.between(order.dueDate(), order.completedAt() == null
                        ? today() : LocalDate.ofInstant(order.completedAt(), settings.timeZone()))))
                .toList();
    }

    private int threshold() {
        return settings.recommendationThresholds().pmOverdueDays();
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), settings.timeZone());
    }
}
