package com.workix.workorder.internal.service;

import com.workix.workorder.WorkOrderFigures;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderFiguresRepository.DueRow;
import com.workix.workorder.internal.domain.WorkOrderFiguresRepository.EquipmentCount;
import com.workix.workorder.internal.domain.WorkOrderFiguresRepository;
import com.workix.workorder.internal.domain.WorkOrderFiguresRepository.LaborRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
class WorkOrderFiguresService implements WorkOrderFigures {

    /** Stands in for "no equipment chosen": PostgreSQL cannot tell the type of a bare null parameter. */
    private static final UUID NONE = new UUID(0, 0);

    private final WorkOrderFiguresRepository figures;

    WorkOrderFiguresService(WorkOrderFiguresRepository figures) {
        this.figures = figures;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<WorkOrderPriority, Long> openByPriority() {
        Map<WorkOrderPriority, Long> counts = new LinkedHashMap<>();
        Stream.of(WorkOrderPriority.values())
                .sorted(Comparator.comparingInt(WorkOrderPriority::rank).reversed())
                .forEach(priority -> counts.put(priority, 0L));
        figures.countByPriority(WorkOrderStatus.UNFINISHED)
                .forEach(row -> counts.put(row.getPriority(), row.getCount()));
        return counts;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Long> openByEquipment() {
        return figures.countByEquipment(WorkOrderStatus.UNFINISHED).stream()
                .collect(Collectors.toMap(EquipmentCount::getEquipmentId, EquipmentCount::getCount));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, List<DueOrder>> preventiveDueByEquipment(LocalDate from, LocalDate to) {
        return figures.findPreventiveDue(from, to).stream()
                .collect(Collectors.groupingBy(DueRow::equipmentId,
                        Collectors.mapping(DueRow::order, Collectors.toList())));
    }

    @Override
    @Transactional(readOnly = true)
    public List<DueOrder> preventiveDue(LocalDate from, LocalDate to) {
        return figures.findPreventiveDue(from, to).stream()
                .map(DueRow::order)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CompletedOrder> completed(Instant from, Instant to, UUID equipmentId) {
        Map<UUID, CompletedOrder> orders = new HashMap<>();
        figures.findCompleted(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId)
                .forEach(row -> orders.merge(row.id(), row, (order, more) -> new CompletedOrder(order.id(),
                        order.equipmentId(), order.laborHours().add(more.laborHours()))));
        return List.copyOf(orders.values());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OrderLabor> labor(UUID workOrderId) {
        return figures.findLabor(workOrderId).map(WorkOrderFiguresService::labor);
    }

    private static OrderLabor labor(LaborRow row) {
        return new OrderLabor(row.getId(), WorkOrder.formatNumber(row.getNumber()), row.getTitle(), row.getType(),
                row.getStatus(), row.getEquipmentId(), row.getCompletedAt(),
                row.getLaborHours() == null ? BigDecimal.ZERO : row.getLaborHours());
    }
}
