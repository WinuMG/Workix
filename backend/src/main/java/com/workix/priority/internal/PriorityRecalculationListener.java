package com.workix.priority.internal;

import com.workix.equipment.EquipmentCriticalityChanged;
import com.workix.equipment.EquipmentStatusChanged;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Recalculates priorities when the equipment behind unfinished work orders changes (US-07.1, sub-task 07.1.4). Runs
 * after the equipment change is committed, in the event's organization. Delivered at least once: a repeated event
 * finds the ratings unchanged and stores nothing.
 */
@Component
class PriorityRecalculationListener {

    private final PriorityRecalculationService recalculation;

    PriorityRecalculationListener(PriorityRecalculationService recalculation) {
        this.recalculation = recalculation;
    }

    /** Stopping raises the urgency of the equipment's orders to 5; restarting lowers it again. */
    @ApplicationModuleListener
    void on(EquipmentStatusChanged event) {
        recalculation.equipmentStatusChanged(event.equipmentId(), event.newStatus());
    }

    @ApplicationModuleListener
    void on(EquipmentCriticalityChanged event) {
        recalculation.criticalityChanged(event.equipmentId(), event.newCriticality());
    }
}
