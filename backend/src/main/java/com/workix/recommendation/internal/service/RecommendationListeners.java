package com.workix.recommendation.internal.service;

import com.workix.failureanalysis.FailureReported;
import com.workix.failureanalysis.InvestigationCompleted;
import com.workix.inventory.CriticalStockChanged;
import com.workix.inventory.PurchaseRequestStatusChanged;
import com.workix.maintenance.MaintenanceScheduleChanged;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.workorder.WorkOrderStatusChanged;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * What cannot wait for the night (US-13.1, US-13.2): REPEAT_FAILURE runs when a breakdown is reported and
 * CRITICAL_STOCK_LOW when a critical spare crosses its minimum; a problem that was solved expires its recommendation,
 * and finished work completes it. Each listener runs after the other module's change committed, in its organization,
 * and can run twice without harm.
 */
@Component
class RecommendationListeners {

    private final RecommendationEngine engine;
    private final RecommendationWork work;

    RecommendationListeners(RecommendationEngine engine, RecommendationWork work) {
        this.engine = engine;
        this.work = work;
    }

    /** Every breakdown, not only those that raised an alert: one can also join an investigation that is open. */
    @ApplicationModuleListener
    void on(FailureReported event) {
        engine.evaluate(RecommendationRule.REPEAT_FAILURE, event.equipmentId());
    }

    @ApplicationModuleListener
    void on(CriticalStockChanged event) {
        engine.evaluate(RecommendationRule.CRITICAL_STOCK_LOW, event.partId());
    }

    /** The maintenance was done, postponed or paused. New overdue work waits for the nightly run. */
    @ApplicationModuleListener
    void on(MaintenanceScheduleChanged event) {
        engine.recheck(RecommendationRule.PM_OVERDUE, event.equipmentId());
    }

    @ApplicationModuleListener
    void on(WorkOrderStatusChanged event) {
        if (RecommendationWork.isFinal(event.newStatus())) {
            work.follow(ActionType.WORK_ORDER, event.workOrderId());
        }
    }

    /** Only a request that ended can change anything: what arrives is followed by the part's stock. */
    @ApplicationModuleListener
    void on(PurchaseRequestStatusChanged event) {
        if (!event.newStatus().isOpen()) {
            work.follow(ActionType.PURCHASE_REQUEST, event.purchaseRequestId());
        }
    }

    @ApplicationModuleListener
    void on(InvestigationCompleted event) {
        work.follow(ActionType.INVESTIGATION, event.investigationId());
        engine.recheck(RecommendationRule.REPEAT_FAILURE, event.equipmentId());
    }
}
