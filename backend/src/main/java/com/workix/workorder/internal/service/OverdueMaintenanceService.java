package com.workix.workorder.internal.service;

import com.workix.workorder.OverdueMaintenance;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
class OverdueMaintenanceService implements OverdueMaintenance {

    private static final Sort LONGEST_OVERDUE_FIRST = Sort.by("dueDate", "number");

    private final WorkOrderRepository workOrders;

    OverdueMaintenanceService(WorkOrderRepository workOrders) {
        this.workOrders = workOrders;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OverdueOrder> preventive(LocalDate today, int gracePeriodDays) {
        LocalDate dueBefore = today.minusDays(gracePeriodDays);
        Specification<WorkOrder> overdue = (root, query, cb) -> cb.and(
                cb.equal(root.get("type"), WorkOrderType.PREVENTIVE),
                root.get("status").in(WorkOrderStatus.UNFINISHED),
                cb.lessThan(root.get("dueDate"), dueBefore));
        return workOrders.findAll(overdue, LONGEST_OVERDUE_FIRST).stream()
                .map(order -> new OverdueOrder(order.getId(), WorkOrder.formatNumber(order.getNumber()),
                        order.getTitle(), order.getEquipmentId(), order.getPriority(), order.getDueDate(),
                        order.getLeadTechnicianId()))
                .toList();
    }
}
