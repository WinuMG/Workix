package com.workix.priority.internal;

import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityCalculation;
import com.workix.priority.PriorityCalculation.Contributions;
import com.workix.priority.PriorityFactors;
import com.workix.workorder.WorkOrderPriority;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * The FR-07 formula, with exact decimal arithmetic: {@code P = wC·C + wS·S + wI·I + wR·R + wU·U}, rounded half up to
 * two decimals, then banded; the safety overrides are applied after the score.
 */
final class PriorityCalculator {

    static final BigDecimal CRITICAL_FROM = new BigDecimal("4.50");
    static final BigDecimal HIGH_FROM = new BigDecimal("3.75");
    static final BigDecimal MEDIUM_FROM = new BigDecimal("2.50");

    private PriorityCalculator() {
    }

    /**
     * @param algorithmVersion stored with the result; {@code null} when the calculation is not stored
     * @throws IllegalArgumentException when the weights do not add up to exactly 1.00
     */
    static PriorityCalculation calculate(PriorityFactors factors, PriorityWeights weights, String algorithmVersion) {
        Objects.requireNonNull(factors, "factors");
        Objects.requireNonNull(weights, "weights");
        BigDecimal total = weights.criticality().add(weights.severity()).add(weights.impact()).add(weights.safety())
                .add(weights.urgency());
        if (total.compareTo(BigDecimal.ONE) != 0) {
            throw new IllegalArgumentException("Priority weights must add up to 1.00, not " + total);
        }
        Contributions contributions = new Contributions(
                contribution(weights.criticality(), factors.criticality()),
                contribution(weights.severity(), factors.severity()),
                contribution(weights.impact(), factors.impact()),
                contribution(weights.safety(), factors.safetyRisk()),
                contribution(weights.urgency(), factors.urgency()));
        BigDecimal score = contributions.criticality().add(contributions.severity()).add(contributions.impact())
                .add(contributions.safety()).add(contributions.urgency())
                .setScale(2, RoundingMode.HALF_UP);
        WorkOrderPriority band = band(score);
        WorkOrderPriority safetyMinimum = safetyMinimum(factors.safetyRisk());
        WorkOrderPriority priority = safetyMinimum != null && safetyMinimum.rank() > band.rank() ? safetyMinimum : band;
        return new PriorityCalculation(factors, contributions, score, band, safetyMinimum, priority,
                algorithmVersion);
    }

    /** 4.50 or more Critical; 3.75 to 4.49 High; 2.50 to 3.74 Medium; below 2.50 Low. */
    static WorkOrderPriority band(BigDecimal roundedScore) {
        if (roundedScore.compareTo(CRITICAL_FROM) >= 0) {
            return WorkOrderPriority.CRITICAL;
        }
        if (roundedScore.compareTo(HIGH_FROM) >= 0) {
            return WorkOrderPriority.HIGH;
        }
        if (roundedScore.compareTo(MEDIUM_FROM) >= 0) {
            return WorkOrderPriority.MEDIUM;
        }
        return WorkOrderPriority.LOW;
    }

    /** Mandatory safety overrides: R = 5 is Critical, R = 4 at least High. */
    static WorkOrderPriority safetyMinimum(int safetyRisk) {
        return switch (safetyRisk) {
            case 5 -> WorkOrderPriority.CRITICAL;
            case 4 -> WorkOrderPriority.HIGH;
            default -> null;
        };
    }

    private static BigDecimal contribution(BigDecimal weight, int rating) {
        return weight.multiply(BigDecimal.valueOf(rating));
    }
}
