package com.workix.failureanalysis.internal.service;

import com.workix.workorder.WorkOrderStatusChanged;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Keeps a failure report's status in step with its corrective work order (US-06.3, sub-task 06.3.1). Runs after the
 * work order change is committed, in the event's organization.
 */
@Component
class FailureReportListener {

    private final FailureReportService reports;

    FailureReportListener(FailureReportService reports) {
        this.reports = reports;
    }

    @ApplicationModuleListener
    void on(WorkOrderStatusChanged event) {
        reports.followWorkOrder(event.workOrderId(), event.changedBy());
    }
}
