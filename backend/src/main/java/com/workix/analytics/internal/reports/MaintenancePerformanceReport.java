package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.domain.Amounts;
import com.workix.analytics.internal.domain.Compliance;
import com.workix.analytics.internal.domain.Reliability;
import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.analytics.internal.service.ReliabilityService;
import com.workix.analytics.internal.service.ReliabilityService.EquipmentReliability;
import com.workix.equipment.EquipmentFleet;
import com.workix.equipment.EquipmentFleet.FleetEquipment;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.workorder.OverdueMaintenance;
import com.workix.workorder.OverdueMaintenance.OverdueOrder;
import com.workix.workorder.WorkOrderFigures;
import com.workix.workorder.WorkOrderFigures.DueOrder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Compliance, backlog, MTTR and MTBF per piece of equipment and for all of it together (US-12.3), by the definitions
 * of the management dashboard: the figures come from the same calculations. The backlog and overdue work are as of now,
 * everything else is about the period.
 */
@Component
class MaintenancePerformanceReport implements ReportSource {

    private final ReliabilityService reliability;
    private final EquipmentFleet fleet;
    private final WorkOrderFigures workOrders;
    private final OverdueMaintenance overdueMaintenance;
    private final OrganizationSettingsLookup settings;

    MaintenancePerformanceReport(ReliabilityService reliability, EquipmentFleet fleet, WorkOrderFigures workOrders,
            OverdueMaintenance overdueMaintenance, OrganizationSettingsLookup settings) {
        this.reliability = reliability;
        this.fleet = fleet;
        this.workOrders = workOrders;
        this.overdueMaintenance = overdueMaintenance;
        this.settings = settings;
    }

    @Override
    public ReportType type() {
        return ReportType.MAINTENANCE_PERFORMANCE;
    }

    @Override
    public List<Column> columns() {
        return List.of(Column.text("Asset code", 10), Column.text("Equipment", 18),
                Column.number("Open work orders", 8), Column.number("Overdue preventive", 9),
                Column.number("Preventive due", 9), Column.number("Done on time", 8),
                Column.number("Compliance (%)", 10), Column.number("Failures", 8), Column.number("MTBF (h)", 9),
                Column.number("Repairs", 7), Column.number("MTTR (h)", 8), Column.number("Availability (%)", 10),
                Column.number("Unplanned downtime (h)", 10),
                Column.number("Downtime cost (" + settings.currency() + ")", 12));
    }

    /** One row per machine and one for all together. */
    @Override
    public long count(ReportParameters parameters) {
        return parameters.equipmentId() == null ? fleet.all().size() + 1L : 1;
    }

    @Override
    public void write(ReportParameters parameters, Consumer<List<Object>> rows) {
        ReportingPeriod period = reliability.period(parameters.from(), parameters.to());
        ReliabilityService.Report report = reliability.report(period, parameters.equipmentId());
        Map<UUID, Reliability> figures = report.equipment().stream()
                .collect(Collectors.toMap(row -> row.equipment().id(), EquipmentReliability::figures));
        Map<UUID, List<DueOrder>> due =
                workOrders.preventiveDueByEquipment(period.from(), period.lastDaySoFar());
        Map<UUID, Long> open = workOrders.openByEquipment();
        Map<UUID, Long> overdue = overdueMaintenance.preventive(period.today(), settings.pmGracePeriodDays())
                .stream().collect(Collectors.groupingBy(OverdueOrder::equipmentId, Collectors.counting()));

        long openInAll = 0;
        long overdueInAll = 0;
        Compliance complianceOfAll = new Compliance(0, 0);
        for (FleetEquipment machine : machines(parameters.equipmentId())) {
            UUID id = machine.id();
            // Retired equipment that did nothing in the period has nothing to report.
            if (!figures.containsKey(id) && !due.containsKey(id) && !open.containsKey(id)) {
                continue;
            }
            Compliance compliance = Compliance.of(due.getOrDefault(id, List.of()), period.today(), period.zone());
            long openHere = open.getOrDefault(id, 0L);
            long overdueHere = overdue.getOrDefault(id, 0L);
            rows.accept(row(machine.assetCode(), machine.name(), openHere, overdueHere, compliance,
                    figures.getOrDefault(id, Reliability.NONE)));
            openInAll += openHere;
            overdueInAll += overdueHere;
            complianceOfAll = new Compliance(complianceOfAll.due() + compliance.due(),
                    complianceOfAll.completedOnTime() + compliance.completedOnTime());
        }
        if (parameters.equipmentId() == null) {
            rows.accept(row(null, "All equipment", openInAll, overdueInAll, complianceOfAll, report.total()));
        }
    }

    private List<FleetEquipment> machines(UUID equipmentId) {
        return equipmentId == null ? fleet.all() : fleet.find(equipmentId).stream().toList();
    }

    /** What cannot be calculated, for example MTBF without failures, stays empty instead of 0. */
    private static List<Object> row(String assetCode, String name, long open, long overdue, Compliance compliance,
            Reliability figures) {
        return Arrays.asList(assetCode, name, open, overdue, compliance.due(), compliance.completedOnTime(),
                compliance.percent().orElse(null), figures.failures(),
                figures.mtbf().map(Amounts::hours).orElse(null), figures.repairs(),
                figures.mttr().map(Amounts::hours).orElse(null), figures.availability().orElse(null),
                Amounts.hours(figures.unplanned()), Amounts.money(figures.downtimeCost()));
    }
}
