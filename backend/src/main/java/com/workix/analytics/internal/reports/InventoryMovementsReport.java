package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.domain.Amounts;
import com.workix.analytics.internal.domain.TimeSpan;
import com.workix.analytics.internal.service.ReliabilityService;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.StockMovements;
import com.workix.inventory.StockMovements.Movement;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Every receipt, issue, return and adjustment of spare parts in the period, oldest first (US-09.1, US-12.3). */
@Component
class InventoryMovementsReport implements ReportSource {

    private final StockMovements movements;
    private final WorkOrderDirectory workOrders;
    private final UserDirectory users;
    private final OrganizationSettingsLookup settings;
    private final ReliabilityService periods;
    private final EntityManager entityManager;

    InventoryMovementsReport(StockMovements movements, WorkOrderDirectory workOrders, UserDirectory users,
            OrganizationSettingsLookup settings, ReliabilityService periods,
            EntityManager entityManager) {
        this.movements = movements;
        this.workOrders = workOrders;
        this.users = users;
        this.settings = settings;
        this.periods = periods;
        this.entityManager = entityManager;
    }

    @Override
    public ReportType type() {
        return ReportType.INVENTORY_MOVEMENTS;
    }

    @Override
    public List<Column> columns() {
        String currency = settings.currency();
        return List.of(Column.text("Date", 11), Column.text("Part number", 10), Column.text("Part", 15),
                Column.text("Movement", 9), Column.number("Quantity", 8), Column.text("Unit", 5),
                Column.number("Unit cost (" + currency + ")", 9), Column.number("Value (" + currency + ")", 9),
                Column.number("Stock after", 8), Column.text("Work order", 9), Column.text("Reason", 9),
                Column.text("Reference", 10), Column.text("By", 11), Column.text("Notes", 14));
    }

    @Override
    public long count(ReportParameters parameters) {
        TimeSpan span = periods.period(parameters.from(), parameters.to()).span();
        return movements.count(span.start(), span.end(), parameters.partId());
    }

    @Override
    public void write(ReportParameters parameters, Consumer<List<Object>> rows) {
        for (TimeSpan month : MonthlyParts.of(periods.period(parameters.from(), parameters.to()))) {
            List<Movement> found = movements.between(month.start(), month.end(), parameters.partId());
            Map<UUID, WorkOrderSummary> orders = workOrders.findAll(ids(found, Movement::workOrderId));
            Map<UUID, UserSummary> people = users.findUsers(ids(found, Movement::performedBy));
            for (Movement movement : found) {
                WorkOrderSummary order = movement.workOrderId() == null ? null : orders.get(movement.workOrderId());
                UserSummary person = movement.performedBy() == null ? null : people.get(movement.performedBy());
                rows.accept(Arrays.asList(movement.at(), movement.partNumber(), movement.partName(),
                        CellText.words(movement.type()), movement.quantity(), movement.unit(), movement.unitCost(),
                        Amounts.money(movement.quantity().multiply(movement.unitCost())), movement.quantityAfter(),
                        order == null ? null : order.numberLabel(), CellText.words(movement.adjustmentReason()),
                        movement.reference(), person == null ? null : person.fullName(), movement.notes()));
            }
            // Everything read so far would otherwise stay in memory until the report is done.
            entityManager.clear();
        }
    }

    private static List<UUID> ids(List<Movement> found, Function<Movement, UUID> id) {
        return found.stream().map(id).filter(Objects::nonNull).distinct().toList();
    }
}
