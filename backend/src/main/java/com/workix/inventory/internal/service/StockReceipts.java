package com.workix.inventory.internal.service;

import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.StockMovement;
import com.workix.inventory.internal.domain.StockMovementRepository;
import com.workix.inventory.internal.service.LowStockAlerts.Level;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.function.Function;

/**
 * Books delivered goods into stock, whether they were received by hand (US-09.1) or for a purchase request (US-09.4):
 * the quantity and the average cost change together with the movement that says so.
 */
@Component
class StockReceipts {

    private final SparePartRepository parts;
    private final StockMovementRepository movements;
    private final LowStockAlerts lowStock;

    StockReceipts(SparePartRepository parts, StockMovementRepository movements, LowStockAlerts lowStock) {
        this.parts = parts;
        this.movements = movements;
        this.lowStock = lowStock;
    }

    /**
     * @param part     locked by the caller's transaction
     * @param movement makes the movement once the stock has changed, since it records the balance afterwards
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void book(SparePart part, BigDecimal quantity, BigDecimal unitCost, Function<SparePart, StockMovement> movement) {
        Level before = LowStockAlerts.levelOf(part);
        part.receive(quantity, unitCost);
        movements.save(movement.apply(part));
        parts.flush();
        lowStock.check(part, before);
    }
}
