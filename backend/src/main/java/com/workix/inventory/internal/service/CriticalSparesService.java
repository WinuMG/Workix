package com.workix.inventory.internal.service;

import com.workix.inventory.CriticalSpares;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.internal.domain.PurchaseRequestRepository;
import com.workix.inventory.internal.domain.PurchaseRequestRepository.PartQuantity;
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
    private final PurchaseRequestRepository requests;

    CriticalSparesService(SparePartRepository parts, StockMovementRepository movements,
            PurchaseRequestRepository requests) {
        this.parts = parts;
        this.movements = movements;
        this.requests = requests;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SpareStock> belowMinimum() {
        return stock(parts.findCriticallyShort());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SpareStock> find(UUID partId) {
        return stock(parts.findById(partId).stream().toList()).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, SpareStock> findAll(Collection<UUID> partIds) {
        return partIds.isEmpty() ? Map.of() : stock(parts.findAllById(partIds)).stream()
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

    private List<SpareStock> stock(List<SparePart> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Map<UUID, BigDecimal> onOrder = requests.sumOutstanding(found.stream().map(SparePart::getId).toList(),
                        PurchaseRequestStatus.ON_ORDER).stream()
                .collect(Collectors.toMap(PartQuantity::getPartId, PartQuantity::getQuantity));
        return found.stream().map(part -> new SpareStock(part.getId(), part.getPartNumber(), part.getName(),
                part.getUnit(), part.isCritical(), part.getQuantityOnHand(), part.getQuantityReserved(), part.available(),
                part.getMinimumStock(), part.suggestedOrder(onOrder.getOrDefault(part.getId(), BigDecimal.ZERO)),
                part.isCriticallyShort())).toList();
    }
}
