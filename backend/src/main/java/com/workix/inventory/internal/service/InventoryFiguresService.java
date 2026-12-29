package com.workix.inventory.internal.service;

import com.workix.inventory.InventoryFigures;
import com.workix.inventory.internal.domain.InventoryFiguresRepository;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.SparePartRepository.StockSummary;
import com.workix.shared.tenant.TenantContext;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class InventoryFiguresService implements InventoryFigures {

    private final InventoryFiguresRepository figures;
    private final SparePartRepository parts;
    private final JdbcTemplate jdbc;

    InventoryFiguresService(InventoryFiguresRepository figures, SparePartRepository parts, JdbcTemplate jdbc) {
        this.figures = figures;
        this.parts = parts;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, BigDecimal> partsCost(Collection<UUID> workOrderIds) {
        UUID organizationId = TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("Parts cost needs an organization scope"));
        // Plain SQL: a year has tens of thousands of orders, more than a query can have parameters. As one array they
        // are a single parameter.
        Map<UUID, BigDecimal> costs = new HashMap<>();
        jdbc.query("""
                select work_order_id, sum(issued_cost) as cost from work_order_part
                where organization_id = ? and work_order_id = any(?) group by work_order_id""",
                row -> {
                    costs.put(row.getObject("work_order_id", UUID.class), row.getBigDecimal("cost"));
                }, organizationId, workOrderIds.toArray(UUID[]::new));
        return costs;
    }

    @Override
    @Transactional(readOnly = true)
    public LowStock lowStock(int limit) {
        StockSummary summary = parts.summarize();
        List<LowPart> lowest = figures.findLowest(Limit.of(limit)).stream()
                .map(part -> new LowPart(part.getId(), part.getPartNumber(), part.getName(), part.getUnit(),
                        part.available(), part.getMinimumStock()))
                .toList();
        return new LowStock(summary.getLowStock(), summary.getOutOfStock(), lowest);
    }
}
