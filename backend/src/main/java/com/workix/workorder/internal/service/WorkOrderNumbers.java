package com.workix.workorder.internal.service;

import com.workix.shared.tenant.TenantContext;
import com.workix.workorder.internal.domain.WorkOrderRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hands out the organization's next work order number (1, 2, 3, ..., shown as {@code WO-000001}). Two orders created
 * at the same time must not get the same number, so the number is taken under a lock per organization that is held
 * until the creating transaction ends; the unique constraint on {@code (organization_id, number)} is the safety net.
 */
@Component
class WorkOrderNumbers {

    private final WorkOrderRepository workOrders;

    WorkOrderNumbers(WorkOrderRepository workOrders) {
        this.workOrders = workOrders;
    }

    /** Must run inside the transaction that saves the order, so the lock covers the insert. */
    @Transactional(propagation = Propagation.MANDATORY)
    long next() {
        String organization = TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("Work order numbers need an organization scope"))
                .toString();
        workOrders.lockUntilCommit("work_order_number:" + organization);
        return workOrders.findHighestNumber() + 1;
    }
}
