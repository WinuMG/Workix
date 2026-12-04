package com.workix.inventory.internal.service;

import com.workix.workorder.MaintenanceCompleted;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderStatusChanged;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Releases what is still reserved for a work order once it no longer needs parts (US-09.2): when it is closed after
 * verification, or cancelled. Runs after the order's change committed, in its organization; releasing is idempotent.
 */
@Component
class InventoryListeners {

    private final WorkOrderPartService workOrderParts;

    InventoryListeners(WorkOrderPartService workOrderParts) {
        this.workOrderParts = workOrderParts;
    }

    @ApplicationModuleListener
    public void on(MaintenanceCompleted event) {
        workOrderParts.releaseAll(event.workOrderId());
    }

    @ApplicationModuleListener
    public void on(WorkOrderStatusChanged event) {
        if (event.newStatus() == WorkOrderStatus.CANCELLED) {
            workOrderParts.releaseAll(event.workOrderId());
        }
    }
}
