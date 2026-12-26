package com.workix.notification.internal.service;

import com.workix.analytics.ReportExportFinished;
import com.workix.failureanalysis.FailureReported;
import com.workix.inventory.StockBelowMinimum;
import com.workix.priority.PriorityUpdated;
import com.workix.workorder.WorkOrderAssigned;
import com.workix.workorder.WorkOrderCreated;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderPriorityChanged;
import com.workix.workorder.WorkOrderSource;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Turns module events into notifications (US-11.1). Each listener runs after the publishing transaction committed
 * (never when it rolled back), in the event's organization and in its own transaction. An event can be delivered more
 * than once; {@link NotificationSender} writes it once per person.
 */
@Component
class NotificationListeners {

    private final NotificationRules rules;

    NotificationListeners(NotificationRules rules) {
        this.rules = rules;
    }

    @ApplicationModuleListener
    void on(FailureReported event) {
        rules.breakdownReported(event);
    }

    @ApplicationModuleListener
    void on(WorkOrderAssigned event) {
        rules.workOrderAssigned(event);
    }

    /** The priority engine calculated Critical, and had not before. */
    @ApplicationModuleListener
    void on(PriorityUpdated event) {
        if (event.applied() && becameCritical(event.previousPriority(), event.priority())) {
            rules.workOrderBecameCritical(event.eventId(), event.workOrderId());
        }
    }

    /** A manager created the order as Critical. The engine scores the other orders and announces them itself. */
    @ApplicationModuleListener
    void on(WorkOrderCreated event) {
        if (event.source() == WorkOrderSource.MANUAL && becameCritical(null, event.priority())) {
            rules.workOrderBecameCritical(event.eventId(), event.workOrderId());
        }
    }

    /** A manager raised the order to Critical by hand. */
    @ApplicationModuleListener
    void on(WorkOrderPriorityChanged event) {
        if (becameCritical(event.previousPriority(), event.priority())) {
            rules.workOrderBecameCritical(event.eventId(), event.workOrderId());
        }
    }

    @ApplicationModuleListener
    void on(StockBelowMinimum event) {
        rules.stockBelowMinimum(event);
    }

    @ApplicationModuleListener
    void on(ReportExportFinished event) {
        rules.reportExportFinished(event);
    }

    private static boolean becameCritical(WorkOrderPriority previous, WorkOrderPriority current) {
        return current == WorkOrderPriority.CRITICAL && previous != WorkOrderPriority.CRITICAL;
    }
}
