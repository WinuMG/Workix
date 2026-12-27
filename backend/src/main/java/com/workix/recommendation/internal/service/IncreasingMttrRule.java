package com.workix.recommendation.internal.service;

import com.workix.analytics.ReliabilityFigures;
import com.workix.analytics.ReliabilityFigures.EquipmentFigures;
import com.workix.equipment.EquipmentCatalog;
import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.RecommendationThresholds;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.ReviewPeriods;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * MTTR_INCREASING (FR-10, US-13.3): repairs take at least 20% longer on average than in the period before, with at
 * least 3 finished repairs in each.
 */
@Component
class IncreasingMttrRule extends ReliabilityTrendRule {

    private static final String MEASURE = "Mean time to repair";

    private final ReliabilityFigures reliability;
    private final DowntimeEvidence downtime;

    IncreasingMttrRule(EquipmentCatalog equipment, EquipmentInvestigations investigations,
            ReliabilityFigures reliability, DowntimeEvidence downtime, OrganizationSettingsLookup settings,
            Clock clock) {
        super(equipment, investigations, reliability, settings, clock);
        this.reliability = reliability;
        this.downtime = downtime;
    }

    @Override
    public RecommendationRule rule() {
        return RecommendationRule.MTTR_INCREASING;
    }

    @Override
    String investigationSubject() {
        return "Repairs take longer than before";
    }

    @Override
    boolean worse(EquipmentFigures earlier, EquipmentFigures latest, RecommendationThresholds thresholds) {
        int needed = thresholds.minEventsPerWindow();
        return earlier.repairs() >= needed && latest.repairs() >= needed
                && earlier.mttr() != null && latest.mttr() != null && earlier.mttr().isPositive()
                && latest.mttr().multipliedBy(100)
                        .compareTo(earlier.mttr().multipliedBy(100L + thresholds.mttrIncreasePercent())) >= 0;
    }

    @Override
    Problem describe(EquipmentFigures earlier, EquipmentFigures latest, Windows windows,
            RecommendationThresholds thresholds) {
        BigDecimal before = Figures.hours(earlier.mttr());
        BigDecimal now = Figures.hours(latest.mttr());
        BigDecimal higher = Figures.percent(BigDecimal.valueOf(latest.mttr().minus(earlier.mttr()).toSeconds()),
                BigDecimal.valueOf(earlier.mttr().toSeconds()));
        String days = windows.days() + " days";
        return new Problem("A repair took " + Figures.hoursText(now) + " on average in the last " + days + ", "
                + Figures.plain(higher) + "% longer than the " + Figures.hoursText(before) + " before.",
                new Evidence(List.of(
                        new Metric("MTTR, last " + days, now, "hours"),
                        new Metric("MTTR, " + days + " before", before, "hours"),
                        new Metric("Higher by", higher, "%"),
                        Metric.of("Repairs, last " + days, latest.repairs(), null),
                        Metric.of("Repairs, " + days + " before", earlier.repairs(), null)),
                        List.of(Metric.of("Higher by at least", thresholds.mttrIncreasePercent(), "%"),
                                Metric.of("Repairs in each period, at least", thresholds.minEventsPerWindow(), null)),
                        downtime.repairs(latest.equipmentId(), windows.from(), windows.to())));
    }

    @Override
    public Comparison compare(UUID equipmentId, ReviewPeriods periods) {
        BigDecimal before = mttr(equipmentId, periods.before());
        BigDecimal after = mttr(equipmentId, periods.after());
        return before == null || after == null
                ? Comparison.notMeasured(MEASURE, "There was no finished repair in "
                        + (after == null ? "the period after." : "the period before."))
                : Comparison.lowerIsBetter(MEASURE, "hours", before, after);
    }

    private BigDecimal mttr(UUID equipmentId, ReviewPeriods.Days days) {
        return reliability.between(days.from(), days.to(), equipmentId).map(EquipmentFigures::mttr)
                .map(Figures::hours).orElse(null);
    }
}
