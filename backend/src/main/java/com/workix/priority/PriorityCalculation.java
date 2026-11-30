package com.workix.priority;

import com.workix.workorder.WorkOrderPriority;

import java.math.BigDecimal;

/**
 * The result of one priority calculation (FR-07), with each factor's contribution so people can see how the score was
 * built.
 *
 * @param contributions  weight × rating of each factor (unrounded, two decimals at most)
 * @param score          the sum, rounded half up to two decimals
 * @param scorePriority  the band of the score: 4.50 or more Critical, 3.75 High, 2.50 Medium, else Low
 * @param safetyMinimum  the lowest priority the safety rating allows (R = 4 High, R = 5 Critical); {@code null} when
 *                       there is none
 * @param priority       the band, raised to the safety minimum when that is higher
 * @param algorithmVersion for example {@code PRI-1.0}: the weights used; {@code null} for a calculation that was not
 *                       stored
 */
public record PriorityCalculation(PriorityFactors factors, Contributions contributions, BigDecimal score,
        WorkOrderPriority scorePriority, WorkOrderPriority safetyMinimum, WorkOrderPriority priority,
        String algorithmVersion) {

    /** Whether the safety rule raised the priority above the band of the score. */
    public boolean raisedBySafety() {
        return priority != scorePriority;
    }

    public record Contributions(BigDecimal criticality, BigDecimal severity, BigDecimal impact, BigDecimal safety,
            BigDecimal urgency) {
    }
}
