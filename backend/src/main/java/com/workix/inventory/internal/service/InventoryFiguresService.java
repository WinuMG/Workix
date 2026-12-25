package com.workix.inventory.internal.service;

import com.workix.inventory.InventoryFigures;
import com.workix.inventory.internal.domain.InventoryFiguresRepository;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.SparePartRepository.StockSummary;
import org.springframework.data.domain.Limit;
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

    /** Ids per query, well below PostgreSQL's limit on parameters. */
    private static final int BATCH = 1000;

    private final InventoryFiguresRepository figures;
    private final SparePartRepository parts;

    InventoryFiguresService(InventoryFiguresRepository figures, SparePartRepository parts) {
        this.figures = figures;
        this.parts = parts;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, BigDecimal> partsCost(Collection<UUID> workOrderIds) {
        List<UUID> ids = workOrderIds.stream().distinct().toList();
        Map<UUID, BigDecimal> costs = new HashMap<>();
        for (int start = 0; start < ids.size(); start += BATCH) {
            figures.sumIssuedCost(ids.subList(start, Math.min(start + BATCH, ids.size())))
                    .forEach(row -> costs.put(row.getWorkOrderId(), row.getCost()));
        }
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
