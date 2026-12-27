package com.workix.recommendation;

import com.workix.workorder.WorkOrderPriority;

/** The rules that find recommendations (FR-10), with what they are about and how serious the problem is by itself. */
public enum RecommendationRule {

    /** The same kind of failure on the same equipment too often (US-10.1): investigate it. */
    REPEAT_FAILURE(RecommendationSubject.EQUIPMENT, WorkOrderPriority.HIGH),
    /** Preventive maintenance more than a few days overdue: schedule it now. */
    PM_OVERDUE(RecommendationSubject.EQUIPMENT, WorkOrderPriority.MEDIUM),
    /** Less of a critical spare available than its minimum stock: replenish it. */
    CRITICAL_STOCK_LOW(RecommendationSubject.SPARE_PART, WorkOrderPriority.HIGH),
    /** Less time between failures than in the period before: review the equipment's reliability (US-13.3). */
    MTBF_DECLINING(RecommendationSubject.EQUIPMENT, WorkOrderPriority.MEDIUM),
    /** Repairs take longer than in the period before: investigate the delays. */
    MTTR_INCREASING(RecommendationSubject.EQUIPMENT, WorkOrderPriority.MEDIUM),
    /** Several corrective work orders within a few weeks: review the preventive maintenance strategy. */
    REPEATED_CORRECTIVE(RecommendationSubject.EQUIPMENT, WorkOrderPriority.MEDIUM),
    /** Unplanned downtime cost more in a month than the organization accepts: investigate the losses. */
    HIGH_DOWNTIME_COST(RecommendationSubject.EQUIPMENT, WorkOrderPriority.HIGH);

    private final RecommendationSubject subject;
    private final WorkOrderPriority baseSeverity;

    RecommendationRule(RecommendationSubject subject, WorkOrderPriority baseSeverity) {
        this.subject = subject;
        this.baseSeverity = baseSeverity;
    }

    public RecommendationSubject subject() {
        return subject;
    }

    /** The severity of the problem before the equipment's criticality is taken into account. */
    public WorkOrderPriority baseSeverity() {
        return baseSeverity;
    }
}
