package com.workix.inventory.internal.service;

import com.workix.inventory.CriticalSpares;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    CriticalSparesService(SparePartRepository parts) {
        this.parts = parts;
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

    private static SpareStock stock(SparePart part) {
        return new SpareStock(part.getId(), part.getPartNumber(), part.getName(), part.getUnit(),
                part.getQuantityOnHand(), part.getQuantityReserved(), part.available(), part.getMinimumStock(),
                part.isCriticallyShort());
    }
}
