package com.workix.workorder.internal.service;

import com.workix.workorder.CorrectiveOrders;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderFiguresRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
class CorrectiveOrdersService implements CorrectiveOrders {

    private final WorkOrderFiguresRepository orders;

    CorrectiveOrdersService(WorkOrderFiguresRepository orders) {
        this.orders = orders;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> equipmentWithAtLeast(int count, Instant since) {
        return Set.copyOf(orders.findEquipmentWithCorrectiveOrders(count, since));
    }

    @Override
    @Transactional(readOnly = true)
    public List<CorrectiveOrder> between(UUID equipmentId, Instant from, Instant to) {
        return orders.findCorrective(equipmentId, from, to).stream()
                .map(order -> new CorrectiveOrder(order.getId(), WorkOrder.formatNumber(order.getNumber()),
                        order.getTitle(), order.getCreatedAt()))
                .toList();
    }
}
