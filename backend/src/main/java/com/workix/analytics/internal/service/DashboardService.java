package com.workix.analytics.internal.service;

import com.workix.analytics.internal.domain.Compliance;
import com.workix.analytics.internal.domain.MaintenanceCost;
import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.inventory.InventoryFigures;
import com.workix.inventory.InventoryFigures.LowStock;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.workorder.OverdueMaintenance;
import com.workix.workorder.OverdueMaintenance.OverdueOrder;
import com.workix.workorder.WorkOrderFigures;
import com.workix.workorder.WorkOrderPriority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The management dashboard (US-12.2) in one answer. The backlog, overdue maintenance and low stock are as of now; the
 * other figures are about the chosen period.
 */
@Service
public class DashboardService {

    /** How many overdue orders and low parts the dashboard names; the counts always cover all of them. */
    static final int NAMED = 5;

    private final OrganizationSettingsLookup settings;
    private final WorkOrderFigures workOrders;
    private final OverdueMaintenance overdue;
    private final InventoryFigures inventory;
    private final EquipmentCatalog equipment;
    private final ReliabilityService reliability;
    private final MaintenanceCostService costs;

    DashboardService(OrganizationSettingsLookup settings, WorkOrderFigures workOrders, OverdueMaintenance overdue,
            InventoryFigures inventory, EquipmentCatalog equipment, ReliabilityService reliability,
            MaintenanceCostService costs) {
        this.settings = settings;
        this.workOrders = workOrders;
        this.overdue = overdue;
        this.inventory = inventory;
        this.equipment = equipment;
        this.reliability = reliability;
        this.costs = costs;
    }

    /** @param reliability all equipment together; its period is the dashboard's */
    public record Dashboard(ReliabilityService.Report reliability, MaintenanceCost maintenanceCost,
            Map<WorkOrderPriority, Long> openWorkOrders, Overdue overdue, Compliance compliance, LowStock lowStock) {
    }

    /** @param longest the orders overdue the longest */
    public record Overdue(int orders, List<OverdueItem> longest) {
    }

    /** @param equipment what the order is about */
    public record OverdueItem(OverdueOrder order, EquipmentSummary equipment) {
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(ReportingPeriod period) {
        Compliance compliance = Compliance.of(
                workOrders.preventiveDue(period.from(), period.lastDaySoFar()), period.today(), period.zone());
        return new Dashboard(reliability.report(period, null), costs.total(period),
                workOrders.openByPriority(), overdue(period), compliance, inventory.lowStock(NAMED));
    }

    private Overdue overdue(ReportingPeriod period) {
        List<OverdueOrder> orders = overdue.preventive(period.today(), settings.pmGracePeriodDays());
        List<OverdueOrder> longest = orders.stream().limit(NAMED).toList();
        Map<UUID, EquipmentSummary> about =
                equipment.findAll(longest.stream().map(OverdueOrder::equipmentId).toList());
        return new Overdue(orders.size(), longest.stream()
                .map(order -> new OverdueItem(order, about.get(order.equipmentId())))
                .toList());
    }
}
