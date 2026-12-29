package com.workix.analytics.internal.service;

import com.workix.analytics.internal.domain.MaintenanceCost;
import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.equipment.EquipmentFleet;
import com.workix.equipment.EquipmentFleet.FleetEquipment;
import com.workix.inventory.InventoryFigures;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.NotFoundException;
import com.workix.workorder.WorkOrderFigures;
import com.workix.workorder.WorkOrderFigures.CompletedOrder;
import com.workix.workorder.WorkOrderFigures.OrderLabor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Maintenance cost per work order and per equipment (US-12.1, 12.1.3). A work order counts in the period in which its
 * work was completed, with everything it cost. Labor uses the organization's current rate: work orders do not record
 * the rate of the day.
 */
@Service
public class MaintenanceCostService {

    private final OrganizationSettingsLookup settings;
    private final WorkOrderFigures workOrders;
    private final InventoryFigures inventory;
    private final EquipmentFleet fleet;

    MaintenanceCostService(OrganizationSettingsLookup settings, WorkOrderFigures workOrders,
            InventoryFigures inventory, EquipmentFleet fleet) {
        this.settings = settings;
        this.workOrders = workOrders;
        this.inventory = inventory;
        this.fleet = fleet;
    }

    /** @param equipment the equipment that was worked on, most expensive first */
    public record Report(ReportingPeriod period, String currency, BigDecimal laborRatePerHour, MaintenanceCost total,
            List<EquipmentCost> equipment) {
    }

    public record EquipmentCost(FleetEquipment equipment, MaintenanceCost cost) {
    }

    public record WorkOrderCost(OrderLabor order, String currency, BigDecimal laborRatePerHour,
            MaintenanceCost cost) {
    }

    /**
     * @param equipmentId {@code null} for all equipment
     * @throws NotFoundException when the equipment does not exist in the organization
     */
    @Transactional(readOnly = true)
    public Report report(ReportingPeriod period, UUID equipmentId) {
        List<FleetEquipment> equipment = equipmentId == null
                ? fleet.all()
                : List.of(fleet.find(equipmentId).orElseThrow(() -> NotFoundException.of("Equipment", equipmentId)));
        BigDecimal rate = settings.laborRatePerHour();
        Map<UUID, MaintenanceCost> costs = perEquipment(period, equipmentId, rate);
        // The fleet is sorted by asset code and the sort is stable, so equal costs stay in that order.
        List<EquipmentCost> perEquipment = equipment.stream()
                .filter(item -> costs.containsKey(item.id()))
                .map(item -> new EquipmentCost(item, costs.get(item.id())))
                .sorted(Comparator.comparing((EquipmentCost item) -> item.cost().total()).reversed())
                .toList();
        return new Report(period, settings.currency(), rate, sum(costs), perEquipment);
    }

    /** Everything together, without looking up the equipment. */
    @Transactional(readOnly = true)
    public MaintenanceCost total(ReportingPeriod period) {
        return sum(perEquipment(period, null, settings.laborRatePerHour()));
    }

    private Map<UUID, MaintenanceCost> perEquipment(ReportingPeriod period, UUID equipmentId, BigDecimal rate) {
        List<CompletedOrder> orders =
                workOrders.completed(period.span().start(), period.span().end(), equipmentId);
        Map<UUID, BigDecimal> parts = inventory.partsCost(orders.stream().map(CompletedOrder::id).toList());
        Map<UUID, MaintenanceCost> costs = new HashMap<>();
        for (CompletedOrder order : orders) {
            costs.merge(order.equipmentId(), MaintenanceCost.ofOrder(order.laborHours(), rate,
                    parts.getOrDefault(order.id(), BigDecimal.ZERO)), MaintenanceCost::plus);
        }
        return costs;
    }

    private static MaintenanceCost sum(Map<UUID, MaintenanceCost> costs) {
        return costs.values().stream().reduce(MaintenanceCost.NONE, MaintenanceCost::plus);
    }

    /**
     * What one work order cost so far, whatever its status.
     *
     * @throws NotFoundException when the work order does not exist in the organization
     */
    @Transactional(readOnly = true)
    public WorkOrderCost ofWorkOrder(UUID workOrderId) {
        OrderLabor order = workOrders.labor(workOrderId)
                .orElseThrow(() -> NotFoundException.of("Work order", workOrderId));
        BigDecimal rate = settings.laborRatePerHour();
        BigDecimal parts = inventory.partsCost(List.of(workOrderId)).getOrDefault(workOrderId, BigDecimal.ZERO);
        return new WorkOrderCost(order, settings.currency(), rate,
                MaintenanceCost.ofOrder(order.laborHours(), rate, parts));
    }
}
