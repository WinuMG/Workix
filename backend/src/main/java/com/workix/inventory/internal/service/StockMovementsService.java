package com.workix.inventory.internal.service;

import com.workix.inventory.StockMovements;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.StockMovementRepository;
import com.workix.inventory.internal.domain.StockMovementRepository.MovementRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
class StockMovementsService implements StockMovements {

    /** Stands in for "no part chosen": PostgreSQL cannot tell the type of a bare null parameter. */
    private static final UUID NONE = new UUID(0, 0);

    private final StockMovementRepository movements;
    private final SparePartRepository parts;

    StockMovementsService(StockMovementRepository movements, SparePartRepository parts) {
        this.movements = movements;
        this.parts = parts;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> partLabel(UUID partId) {
        return parts.findById(partId).map(part -> part.getPartNumber() + " " + part.getName());
    }

    @Override
    @Transactional(readOnly = true)
    public long count(Instant from, Instant to, UUID partId) {
        return movements.countBetween(from, to, partId == null, partId == null ? NONE : partId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Movement> between(Instant from, Instant to, UUID partId) {
        return movements.findBetween(from, to, partId == null, partId == null ? NONE : partId).stream()
                .map(StockMovementsService::movement)
                .toList();
    }

    private static Movement movement(MovementRow row) {
        return new Movement(row.getId(), row.getCreatedAt(), row.getPartNumber(), row.getPartName(), row.getUnit(),
                row.getType().name(), row.getQuantity(), row.getUnitCost(), row.getQuantityAfter(),
                row.getAdjustmentReason() == null ? null : row.getAdjustmentReason().name(), row.getReference(),
                row.getNotes(), row.getWorkOrderId(), row.getPerformedBy());
    }
}
