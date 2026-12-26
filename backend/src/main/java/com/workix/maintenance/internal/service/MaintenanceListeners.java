package com.workix.maintenance.internal.service;

import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.equipment.MeterReadingRecorded;
import com.workix.workorder.MaintenanceCompleted;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Keeps schedules in step with their work orders and equipment. Runs after the change is committed, in the event's
 * organization; events are delivered at least once and the reactions are idempotent.
 */
@Component
class MaintenanceListeners {

    private final PreventiveWorkOrderService preventive;

    MaintenanceListeners(PreventiveWorkOrderService preventive) {
        this.preventive = preventive;
    }

    /** Closing a schedule's work order sets its next due date (US-08.2). */
    @ApplicationModuleListener
    void on(MaintenanceCompleted event) {
        if (event.scheduleId() != null) {
            preventive.workOrderClosed(event.scheduleId(), event.workOrderId(),
                    event.completedAt() != null ? event.completedAt() : event.closedAt());
        }
    }

    /** A new reading shows how much the equipment runs, so its schedules by operating hours are due sooner or later. */
    @ApplicationModuleListener
    void on(MeterReadingRecorded event) {
        preventive.meterRead(event.equipmentId());
    }

    /** Retired equipment cannot be scheduled (US-08.1): its schedules are paused. */
    @ApplicationModuleListener
    void on(EquipmentStatusChanged event) {
        if (event.newStatus() == EquipmentStatus.RETIRED) {
            preventive.equipmentRetired(event.equipmentId());
        }
    }
}
