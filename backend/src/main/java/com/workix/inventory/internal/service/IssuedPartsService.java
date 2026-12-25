package com.workix.inventory.internal.service;

import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.WorkOrderPart;
import com.workix.inventory.internal.domain.WorkOrderPartRepository;
import com.workix.workorder.IssuedParts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tells the work order module which parts are still out on an order (US-05.3, US-09.2), so it is not cancelled with
 * parts unaccounted for. Parts issued to an order count as used once the order is completed; before that, every
 * issued part that was not given back is outstanding.
 */
@Service
class IssuedPartsService implements IssuedParts {

    private final WorkOrderPartRepository lines;
    private final SparePartRepository parts;

    IssuedPartsService(WorkOrderPartRepository lines, SparePartRepository parts) {
        this.lines = lines;
        this.parts = parts;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OutstandingPart> outstanding(UUID workOrderId) {
        List<WorkOrderPart> outstanding = lines.findOutstanding(workOrderId);
        if (outstanding.isEmpty()) {
            return List.of();
        }
        Map<UUID, SparePart> partsById = parts.findAllById(outstanding.stream().map(WorkOrderPart::getPartId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(SparePart::getId, Function.identity()));
        return outstanding.stream().map(line -> {
            SparePart part = partsById.get(line.getPartId());
            return new OutstandingPart(part.getPartNumber(), part.getName(), line.inUse(), part.getUnit());
        }).toList();
    }
}
