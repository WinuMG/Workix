package com.workix.recommendation.internal.domain;

import com.workix.equipment.Criticality;
import com.workix.recommendation.RecommendationRule;
import com.workix.workorder.WorkOrderPriority;

import java.util.Objects;

/**
 * What a rule found about a subject now.
 *
 * @param summary the problem in one sentence, for the list
 */
public record Finding(WorkOrderPriority priority, String summary, Evidence evidence) {

    /** The width of the summary column. */
    static final int MAX_SUMMARY = 500;

    public Finding {
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(evidence, "evidence");
        summary = summary.length() > MAX_SUMMARY ? summary.substring(0, MAX_SUMMARY - 1) + "…" : summary;
    }

    /**
     * The priority of a recommendation (FR-10): halfway between the rule's base severity and the equipment's
     * criticality, on the Low to Critical scale of work orders, rounded up. An overdue maintenance (Medium) is High on
     * a Critical machine and Medium on a Low one.
     */
    public static WorkOrderPriority priority(RecommendationRule rule, Criticality criticality) {
        int rank = Math.ceilDiv(rule.baseSeverity().rank() + WorkOrderPriority.valueOf(criticality.name()).rank(), 2);
        for (WorkOrderPriority priority : WorkOrderPriority.values()) {
            if (priority.rank() == rank) {
                return priority;
            }
        }
        throw new IllegalStateException("No priority has rank " + rank);
    }
}
