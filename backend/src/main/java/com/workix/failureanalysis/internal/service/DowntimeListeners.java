package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.FailureReported;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderStatusChanged;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Objects;

/**
 * Keeps downtime in step with breakdowns and repairs (US-06.2). Runs after the publishing transaction committed, in
 * the event's organization; both reactions are idempotent because an event can be delivered more than once.
 */
@Component
class DowntimeListeners {

    private final DowntimeService downtime;
    private final Clock clock;

    DowntimeListeners(DowntimeService downtime, Clock clock) {
        this.downtime = downtime;
        this.clock = clock;
    }

    /** A breakdown that stopped the equipment opens unplanned downtime. */
    @ApplicationModuleListener
    public void on(FailureReported event) {
        downtime.openForBreakdown(event);
    }

    /** Completing the repair ends the downtime linked to the work order. */
    @ApplicationModuleListener
    public void on(WorkOrderStatusChanged event) {
        if (event.newStatus() == WorkOrderStatus.COMPLETED) {
            downtime.closeForCompletedWorkOrder(event.workOrderId(),
                    Objects.requireNonNullElseGet(event.changedAt(), clock::instant), event.changedBy());
        }
    }
}
