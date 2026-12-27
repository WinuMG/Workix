package com.workix.inventory.internal.service;

import com.workix.inventory.CriticalSpares;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.StockMovementRepository;
import com.workix.inventory.internal.domain.StockMovementRepository.MovementRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class CriticalSparesService implements CriticalSpares {

    private final SparePartRepository parts;
    private final StockMovementRepository movements;

    CriticalSparesService(SparePartRepository parts, StockMovementRepository movements) {
        this.parts = parts;
        this.movements = movements;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SpareStock> belowMinimum() {
        return parts.findCriticallyShort().stream().map(CriticalSparesService::stock).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SpareStock> find(UUID partId) {
        return parts.findById(partId).map(CriticalSparesService::stock);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, SpareStock> findAll(Collection<UUID> partIds) {
        return partIds.isEmpty() ? Map.of() : parts.findAllById(partIds).stream().map(CriticalSparesService::stock)
                .collect(Collectors.toMap(SpareStock::id, Function.identity()));
    }

    @Override
    @Transactional(readOnly = true)
    public int daysBelowMinimum(UUID partId, LocalDate from, LocalDate to, ZoneId zone) {
        SparePart part = parts.findById(partId).orElse(null);
        if (part == null) {
            return 0;
        }
        List<MovementRow> all = movements.findBetween(Instant.EPOCH, to.plusDays(1).atStartOfDay(zone).toInstant(),
                false, partId);
        LocalDate registered = LocalDate.ofInstant(part.getCreatedAt(), zone);
        BigDecimal onHand = BigDecimal.ZERO;
        int next = 0;
        int days = 0;
        for (LocalDate day = from.isBefore(registered) ? registered : from; !day.isAfter(to); day = day.plusDays(1)) {
            Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
            while (next < all.size() && all.get(next).getCreatedAt().isBefore(end)) {
                onHand = all.get(next++).getQuantityAfter();
            }
            if (onHand.compareTo(part.getMinimumStock()) < 0) {
                days++;
            }
        }
        return days;
    }

    /** What to order: the reorder quantity, or at least what is missing up to the minimum. */
    private static BigDecimal toOrder(SparePart part) {
        BigDecimal missing = part.getMinimumStock().subtract(part.available()).max(BigDecimal.ZERO);
        return part.getReorderQuantity() == null ? missing : part.getReorderQuantity().max(missing);
    }

    private static SpareStock stock(SparePart part) {
        return new SpareStock(part.getId(), part.getPartNumber(), part.getName(), part.getUnit(),
                part.getQuantityOnHand(), part.getQuantityReserved(), part.available(), part.getMinimumStock(),
                toOrder(part), part.isCriticallyShort());
    }
}
