package com.workix.analytics.internal.web;

import com.workix.analytics.internal.domain.Amounts;
import com.workix.analytics.internal.domain.Compliance;
import com.workix.analytics.internal.domain.MaintenanceCost;
import com.workix.analytics.internal.domain.Reliability;
import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.analytics.internal.service.DashboardService;
import com.workix.analytics.internal.service.DashboardService.Dashboard;
import com.workix.analytics.internal.service.MaintenanceCostService;
import com.workix.analytics.internal.service.MaintenanceCostService.WorkOrderCost;
import com.workix.analytics.internal.service.ReliabilityService.EquipmentReliability;
import com.workix.analytics.internal.service.ReliabilityService.Report;
import com.workix.analytics.internal.service.ReliabilityService.TrendPoint;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentFleet.FleetEquipment;
import com.workix.inventory.InventoryFigures.LowPart;
import com.workix.inventory.InventoryFigures.LowStock;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/** Responses of the analytics API. Hours and money have two decimals, percentages one. */
final class AnalyticsDtos {

    private AnalyticsDtos() {
    }

    /**
     * @param from     first day, in the factory's time zone
     * @param to       last day, inclusive
     * @param timeZone the factory's time zone
     * @param step     DAY, WEEK or MONTH: how the trend is cut up
     */
    record PeriodResponse(LocalDate from, LocalDate to, String timeZone, ReportingPeriod.Step step) {

        static PeriodResponse of(ReportingPeriod period) {
            return new PeriodResponse(period.from(), period.to(), period.zone().getId(), period.step());
        }
    }

    record EquipmentRef(UUID id, String assetCode, String name) {

        static EquipmentRef of(FleetEquipment equipment) {
            return new EquipmentRef(equipment.id(), equipment.assetCode(), equipment.name());
        }

        static EquipmentRef of(EquipmentSummary equipment) {
            return equipment == null
                    ? null
                    : new EquipmentRef(equipment.id(), equipment.assetCode(), equipment.name());
        }
    }

    /** Where operating time comes from: the working calendar minus downtime, or the hour meter (US-12.5). */
    enum OperatingTimeSource {
        SCHEDULED,
        METER;

        static OperatingTimeSource of(boolean meter) {
            return meter ? METER : SCHEDULED;
        }
    }

    // --- Downtime -----------------------------------------------------------------------------------------------

    /** @param equipment only equipment that was down, most unplanned downtime first */
    record DowntimeCostReport(PeriodResponse period, String currency, BigDecimal plannedHours, BigDecimal unplannedHours,
            BigDecimal downtimeCost, List<TrendResponse> trend, List<EquipmentDowntime> equipment) {

        static DowntimeCostReport of(Report report) {
            Reliability total = report.total();
            return new DowntimeCostReport(PeriodResponse.of(report.period()), report.currency(),
                    Amounts.hours(total.planned()), Amounts.hours(total.unplanned()), total.downtimeCost(),
                    TrendResponse.of(report.trend()),
                    rows(report, Reliability::hasDowntime,
                            Comparator.comparing(Reliability::unplanned).reversed(), EquipmentDowntime::of));
        }
    }

    record TrendResponse(LocalDate from, LocalDate to, BigDecimal plannedHours, BigDecimal unplannedHours) {

        static List<TrendResponse> of(List<TrendPoint> trend) {
            return trend.stream()
                    .map(point -> new TrendResponse(point.from(), point.to(),
                            Amounts.hours(point.downtime().planned()), Amounts.hours(point.downtime().unplanned())))
                    .toList();
        }
    }

    record EquipmentDowntime(EquipmentRef equipment, BigDecimal plannedHours, BigDecimal unplannedHours,
            BigDecimal costPerHour, BigDecimal downtimeCost) {

        static EquipmentDowntime of(EquipmentReliability item) {
            return new EquipmentDowntime(EquipmentRef.of(item.equipment()), Amounts.hours(item.figures().planned()),
                    Amounts.hours(item.figures().unplanned()), item.equipment().downtimeCostPerHour(),
                    item.figures().downtimeCost());
        }
    }

    // --- MTTR ---------------------------------------------------------------------------------------------------

    /**
     * @param mttrHours {@code null} when no repair ended
     * @param equipment only equipment that was repaired, slowest repairs first
     */
    record MttrReport(PeriodResponse period, BigDecimal mttrHours, int repairEvents, BigDecimal repairHours,
            List<EquipmentMttr> equipment) {

        static MttrReport of(Report report) {
            Reliability total = report.total();
            return new MttrReport(PeriodResponse.of(report.period()), hoursOrNull(total.mttr().orElse(null)),
                    total.repairs(), Amounts.hours(total.repairTime()),
                    rows(report, figures -> figures.repairs() > 0,
                            Comparator.comparing((Reliability figures) -> figures.mttr().orElseThrow()).reversed(),
                            EquipmentMttr::of));
        }
    }

    record EquipmentMttr(EquipmentRef equipment, BigDecimal mttrHours, int repairEvents, BigDecimal repairHours) {

        static EquipmentMttr of(EquipmentReliability item) {
            Reliability figures = item.figures();
            return new EquipmentMttr(EquipmentRef.of(item.equipment()), hoursOrNull(figures.mttr().orElse(null)),
                    figures.repairs(), Amounts.hours(figures.repairTime()));
        }
    }

    // --- MTBF ---------------------------------------------------------------------------------------------------

    /**
     * @param mtbfHours          {@code null} when there were no failures
     * @param noFailuresInPeriod say so instead of showing a number (FR-09)
     * @param operatingTimeSource the organization's setting; equipment whose readings do not cover the period still
     *                           uses the scheduled time, see its own operatingTimeSource
     * @param equipment          only equipment that failed, shortest time between failures first
     */
    record MtbfReport(PeriodResponse period, BigDecimal mtbfHours, boolean noFailuresInPeriod, int failures,
            BigDecimal operatingHours, OperatingTimeSource operatingTimeSource, List<EquipmentMtbf> equipment) {

        static MtbfReport of(Report report) {
            Reliability total = report.total();
            return new MtbfReport(PeriodResponse.of(report.period()), hoursOrNull(total.mtbf().orElse(null)),
                    total.failures() == 0, total.failures(), Amounts.hours(total.operating()),
                    OperatingTimeSource.of(report.meterBased()),
                    rows(report, figures -> figures.failures() > 0,
                            Comparator.comparing((Reliability figures) -> figures.mtbf().orElseThrow()),
                            EquipmentMtbf::of));
        }
    }

    record EquipmentMtbf(EquipmentRef equipment, BigDecimal mtbfHours, int failures, BigDecimal operatingHours,
            OperatingTimeSource operatingTimeSource) {

        static EquipmentMtbf of(EquipmentReliability item) {
            Reliability figures = item.figures();
            return new EquipmentMtbf(EquipmentRef.of(item.equipment()), hoursOrNull(figures.mtbf().orElse(null)),
                    figures.failures(), Amounts.hours(figures.operating()),
                    OperatingTimeSource.of(figures.metered() > 0));
        }
    }

    // --- Availability -------------------------------------------------------------------------------------------

    /**
     * @param availabilityPercent {@code null} when nothing was scheduled and nothing was down
     * @param equipment           all equipment in service, lowest availability first
     */
    record AvailabilityReport(PeriodResponse period, BigDecimal availabilityPercent, BigDecimal scheduledHours,
            BigDecimal plannedDowntimeHours, BigDecimal unplannedDowntimeHours, BigDecimal operatingHours,
            OperatingTimeSource operatingTimeSource, List<EquipmentAvailability> equipment) {

        static AvailabilityReport of(Report report) {
            Reliability total = report.total();
            return new AvailabilityReport(PeriodResponse.of(report.period()), total.availability().orElse(null),
                    Amounts.hours(total.scheduled()), Amounts.hours(total.planned()),
                    Amounts.hours(total.unplanned()), Amounts.hours(total.operating()),
                    OperatingTimeSource.of(report.meterBased()),
                    rows(report, figures -> true,
                            Comparator.comparing((Reliability figures) -> figures.availability().orElse(null),
                                    Comparator.nullsLast(Comparator.naturalOrder())),
                            EquipmentAvailability::of));
        }
    }

    record EquipmentAvailability(EquipmentRef equipment, BigDecimal availabilityPercent, BigDecimal scheduledHours,
            BigDecimal plannedDowntimeHours, BigDecimal unplannedDowntimeHours, BigDecimal operatingHours,
            OperatingTimeSource operatingTimeSource) {

        static EquipmentAvailability of(EquipmentReliability item) {
            Reliability figures = item.figures();
            return new EquipmentAvailability(EquipmentRef.of(item.equipment()), figures.availability().orElse(null),
                    Amounts.hours(figures.scheduled()), Amounts.hours(figures.planned()),
                    Amounts.hours(figures.unplanned()), Amounts.hours(figures.operating()),
                    OperatingTimeSource.of(figures.metered() > 0));
        }
    }

    // --- Maintenance cost ---------------------------------------------------------------------------------------

    record CostResponse(int workOrders, BigDecimal laborHours, BigDecimal laborCost, BigDecimal partsCost,
            BigDecimal totalCost) {

        static CostResponse of(MaintenanceCost cost) {
            return new CostResponse(cost.workOrders(), cost.laborHours(), cost.laborCost(), cost.partsCost(),
                    cost.total());
        }
    }

    record MaintenanceCostReport(PeriodResponse period, String currency, BigDecimal laborRatePerHour,
            CostResponse total, List<EquipmentCostResponse> equipment) {

        static MaintenanceCostReport of(MaintenanceCostService.Report report) {
            return new MaintenanceCostReport(PeriodResponse.of(report.period()), report.currency(),
                    report.laborRatePerHour(), CostResponse.of(report.total()),
                    report.equipment().stream()
                            .map(item -> new EquipmentCostResponse(EquipmentRef.of(item.equipment()),
                                    CostResponse.of(item.cost())))
                            .toList());
        }
    }

    record EquipmentCostResponse(EquipmentRef equipment, CostResponse cost) {
    }

    /** @param id the work order's id */
    record WorkOrderCostResponse(UUID id, String numberLabel, String title, WorkOrderType type,
            WorkOrderStatus status, UUID equipmentId, Instant completedAt, String currency,
            BigDecimal laborRatePerHour, BigDecimal laborHours, BigDecimal laborCost, BigDecimal partsCost,
            BigDecimal totalCost) {

        static WorkOrderCostResponse of(WorkOrderCost item) {
            MaintenanceCost cost = item.cost();
            return new WorkOrderCostResponse(item.order().id(), item.order().numberLabel(), item.order().title(),
                    item.order().type(), item.order().status(), item.order().equipmentId(),
                    item.order().completedAt(), item.currency(), item.laborRatePerHour(), cost.laborHours(),
                    cost.laborCost(), cost.partsCost(), cost.total());
        }
    }

    // --- Dashboard ----------------------------------------------------------------------------------------------

    /**
     * @param openWorkOrders open work orders now, and how many of each priority
     * @param preventive     overdue preventive maintenance now, and compliance in the period
     * @param downtime       planned and unplanned downtime in the period
     * @param reliability    all equipment together, in the period
     * @param maintenanceCost work completed in the period
     * @param lowStock       parts at or below their minimum stock now
     */
    record DashboardResponse(PeriodResponse period, String currency, OpenWorkOrders openWorkOrders,
            Preventive preventive, DowntimeSummary downtime, ReliabilitySummary reliability,
            CostResponse maintenanceCost, LowStockResponse lowStock) {

        static DashboardResponse of(Dashboard dashboard) {
            Report report = dashboard.reliability();
            return new DashboardResponse(PeriodResponse.of(report.period()), report.currency(),
                    OpenWorkOrders.of(dashboard), Preventive.of(dashboard.overdue(), dashboard.compliance()),
                    DowntimeSummary.of(report), ReliabilitySummary.of(report),
                    CostResponse.of(dashboard.maintenanceCost().total()), LowStockResponse.of(dashboard.lowStock()));
        }
    }

    /** @param byPriority every priority, highest first */
    record OpenWorkOrders(long total, List<PriorityCount> byPriority) {

        static OpenWorkOrders of(Dashboard dashboard) {
            List<PriorityCount> counts = dashboard.openWorkOrders().entrySet().stream()
                    .map(entry -> new PriorityCount(entry.getKey(), entry.getValue()))
                    .toList();
            return new OpenWorkOrders(counts.stream().mapToLong(PriorityCount::count).sum(), counts);
        }
    }

    record PriorityCount(WorkOrderPriority priority, long count) {
    }

    /**
     * @param longestOverdue    the orders overdue the longest
     * @param compliancePercent {@code null} when no preventive order was due
     */
    record Preventive(int overdue, List<OverdueOrderResponse> longestOverdue, BigDecimal compliancePercent, int due,
            int completedOnTime) {

        static Preventive of(DashboardService.Overdue overdue, Compliance compliance) {
            return new Preventive(overdue.orders(), overdue.longest().stream()
                    .map(item -> new OverdueOrderResponse(item.order().id(), item.order().numberLabel(),
                            item.order().title(), item.order().priority(), item.order().dueDate(),
                            EquipmentRef.of(item.equipment())))
                    .toList(),
                    compliance.percent().orElse(null), compliance.due(), compliance.completedOnTime());
        }
    }

    record OverdueOrderResponse(UUID id, String numberLabel, String title, WorkOrderPriority priority,
            LocalDate dueDate, EquipmentRef equipment) {
    }

    record DowntimeSummary(BigDecimal plannedHours, BigDecimal unplannedHours, BigDecimal downtimeCost,
            List<TrendResponse> trend) {

        static DowntimeSummary of(Report report) {
            return new DowntimeSummary(Amounts.hours(report.total().planned()),
                    Amounts.hours(report.total().unplanned()), report.total().downtimeCost(),
                    TrendResponse.of(report.trend()));
        }
    }

    /**
     * @param mttrHours           {@code null} when no repair ended
     * @param mtbfHours           {@code null} when there were no failures
     * @param operatingTimeSource where the operating time behind MTBF and availability comes from
     * @param availabilityPercent {@code null} when nothing was scheduled and nothing was down
     */
    record ReliabilitySummary(BigDecimal mttrHours, int repairEvents, BigDecimal mtbfHours, int failures,
            BigDecimal availabilityPercent, OperatingTimeSource operatingTimeSource) {

        static ReliabilitySummary of(Report report) {
            Reliability total = report.total();
            return new ReliabilitySummary(hoursOrNull(total.mttr().orElse(null)), total.repairs(),
                    hoursOrNull(total.mtbf().orElse(null)), total.failures(), total.availability().orElse(null),
                    OperatingTimeSource.of(report.meterBased()));
        }
    }

    /** @param lowest the parts that miss the most */
    record LowStockResponse(long parts, long outOfStock, List<LowPart> lowest) {

        static LowStockResponse of(LowStock lowStock) {
            return new LowStockResponse(lowStock.parts(), lowStock.outOfStock(), lowStock.lowest());
        }
    }

    // ------------------------------------------------------------------------------------------------------------

    /** The equipment that belongs in a report, in its order; equal figures stay sorted by asset code. */
    private static <T> List<T> rows(Report report, Predicate<Reliability> relevant, Comparator<Reliability> order,
            Function<EquipmentReliability, T> row) {
        return report.equipment().stream()
                .filter(item -> relevant.test(item.figures()))
                .sorted(Comparator.comparing(EquipmentReliability::figures, order))
                .map(row)
                .toList();
    }

    private static BigDecimal hoursOrNull(Duration duration) {
        return duration == null ? null : Amounts.hours(duration);
    }
}
