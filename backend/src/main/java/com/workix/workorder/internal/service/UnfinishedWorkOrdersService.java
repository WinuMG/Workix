package com.workix.workorder.internal.service;

import com.workix.workorder.UnfinishedWorkOrders;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
class UnfinishedWorkOrdersService implements UnfinishedWorkOrders {

    private static final Sort OLDEST_FIRST = Sort.by("createdAt", "id");

    private final WorkOrderRepository workOrders;

    UnfinishedWorkOrdersService(WorkOrderRepository workOrders) {
        this.workOrders = workOrders;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UnfinishedWorkOrder> forEquipment(UUID equipmentId) {
        Objects.requireNonNull(equipmentId, "equipmentId");
        Specification<WorkOrder> ofEquipment = (root, query, cb) -> cb.equal(root.get("equipmentId"), equipmentId);
        return find(unfinished().and(ofEquipment));
    }

    @Override
    @Transactional(readOnly = true)
    public List<UnfinishedWorkOrder> dueOnOrBefore(LocalDate date) {
        Objects.requireNonNull(date, "date");
        Specification<WorkOrder> due = (root, query, cb) -> cb.lessThanOrEqualTo(root.get("dueDate"), date);
        return find(unfinished().and(due));
    }

    private List<UnfinishedWorkOrder> find(Specification<WorkOrder> spec) {
        return workOrders.findAll(spec, OLDEST_FIRST).stream()
                .map(order -> new UnfinishedWorkOrder(order.getId(), order.getEquipmentId(), order.getType(),
                        order.getDueDate()))
                .toList();
    }

    private static Specification<WorkOrder> unfinished() {
        return (root, query, cb) -> root.get("status").in(WorkOrderStatus.UNFINISHED);
    }
}
