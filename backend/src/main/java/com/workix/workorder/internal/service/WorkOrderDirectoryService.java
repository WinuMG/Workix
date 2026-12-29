package com.workix.workorder.internal.service;

import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class WorkOrderDirectoryService implements WorkOrderDirectory {

    private final WorkOrderRepository workOrders;

    WorkOrderDirectoryService(WorkOrderRepository workOrders) {
        this.workOrders = workOrders;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WorkOrderSummary> find(UUID id) {
        return id == null ? Optional.empty() : workOrders.findById(id).map(WorkOrderDirectoryService::summary);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, WorkOrderSummary> findAll(Collection<UUID> ids) {
        return workOrders.findAllById(new HashSet<>(ids)).stream()
                .map(WorkOrderDirectoryService::summary)
                .collect(Collectors.toMap(WorkOrderSummary::id, Function.identity()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<WorkOrderSummary> lockShared(UUID id) {
        return id == null ? Optional.empty() : workOrders.findSharedById(id).map(WorkOrderDirectoryService::summary);
    }

    private static WorkOrderSummary summary(WorkOrder order) {
        return new WorkOrderSummary(order.getId(), order.getNumber(), WorkOrder.formatNumber(order.getNumber()),
                order.getStatus(), order.getPriority(), order.getPriorityScore(), order.getEquipmentId(),
                order.getLeadTechnicianId(), order.getDueDate(), order.getFailureReportId());
    }
}
