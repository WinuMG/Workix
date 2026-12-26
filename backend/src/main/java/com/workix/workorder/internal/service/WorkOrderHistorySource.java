package com.workix.workorder.internal.service;

import com.workix.equipment.EquipmentHistorySource;
import com.workix.identity.Permission;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderRepository;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The maintenance in an equipment's history (US-04.2): its work orders, finished or not. */
@Component
class WorkOrderHistorySource implements EquipmentHistorySource {

    /** Stands in for "no equipment chosen": PostgreSQL cannot tell the type of a bare null parameter. */
    private static final UUID NONE = new UUID(0, 0);

    private final WorkOrderRepository workOrders;

    WorkOrderHistorySource(WorkOrderRepository workOrders) {
        this.workOrders = workOrders;
    }

    @Override
    public Kind kind() {
        return Kind.WORK_ORDER;
    }

    @Override
    public Permission readPermission() {
        return Permission.WORK_ORDER_READ;
    }

    @Override
    @Transactional(readOnly = true)
    public long count(UUID equipmentId) {
        return workOrders.countByEquipmentId(equipmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Entry> newest(UUID equipmentId, int limit) {
        return workOrders.findNewestOfEquipment(equipmentId, Limit.of(limit)).stream()
                .map(WorkOrderHistorySource::entry).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countBetween(Instant from, Instant to, UUID equipmentId) {
        return workOrders.countBetween(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentEntry> between(Instant from, Instant to, UUID equipmentId) {
        return workOrders.findBetween(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId).stream()
                .map(order -> new EquipmentEntry(order.getEquipmentId(), entry(order)))
                .toList();
    }

    private static Entry entry(WorkOrder order) {
        return new Entry(order.getId(), WorkOrder.formatNumber(order.getNumber()), order.getTitle(),
                order.getType().name(), order.getStatus().name(),
                order.getStartedAt() != null ? order.getStartedAt() : order.getCreatedAt(),
                order.getCancelledAt() != null ? order.getCancelledAt() : order.getCompletedAt());
    }
}
