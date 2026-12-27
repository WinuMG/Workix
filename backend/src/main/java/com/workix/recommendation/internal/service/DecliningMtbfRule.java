package com.workix.recommendation.internal.service;

import com.workix.analytics.ReliabilityFigures;
import com.workix.analytics.ReliabilityFigures.EquipmentFigures;
import com.workix.equipment.EquipmentCatalog;
import com.workix.failureanalysis.EquipmentFailures;
import com.workix.failureanalysis.EquipmentFailures.FailureSummary;
import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.RecommendationThresholds;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Comparison.Better;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.Evidence.RecordType;
import com.workix.recommendation.internal.domain.ReviewPeriods;
import com.workix.recommendation.internal.domain.ReviewPeriods.Days;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * MTBF_DECLINING (FR-10, US-13.3): the mean time between failures is at least 20% lower than in the period before,
 * with at least 3 failures in each.
 */
@Component
class DecliningMtbfRule extends ReliabilityTrendRule {

    private static final String MEASURE = "Mean time between failures";

    private final ReliabilityFigures reliability;
    private final EquipmentFailures failures;
    private final OrganizationSettingsLookup settings;

    DecliningMtbfRule(EquipmentCatalog equipment, EquipmentInvestigations investigations,
            ReliabilityFigures reliability, EquipmentFailures failures, OrganizationSettingsLookup settings,
            Clock clock) {
        super(equipment, investigations, reliability, settings, clock);
        this.reliability = reliability;
        this.failures = failures;
        this.settings = settings;
    }

    @Override
    public RecommendationRule rule() {
        return RecommendationRule.MTBF_DECLINING;
    }

    @Override
    String investigationSubject() {
        return "It fails more often than before";
    }

    @Override
    boolean worse(EquipmentFigures earlier, EquipmentFigures latest, RecommendationThresholds thresholds) {
        int needed = thresholds.minEventsPerWindow();
        return earlier.failures() >= needed && latest.failures() >= needed
                && earlier.mtbf() != null && latest.mtbf() != null && earlier.mtbf().isPositive()
                && latest.mtbf().multipliedBy(100)
                        .compareTo(earlier.mtbf().multipliedBy(100L - thresholds.mtbfDeclinePercent())) <= 0;
    }

    @Override
    Problem describe(EquipmentFigures earlier, EquipmentFigures latest, Windows windows,
            RecommendationThresholds thresholds) {
        BigDecimal before = Figures.hours(earlier.mtbf());
        BigDecimal now = Figures.hours(latest.mtbf());
        BigDecimal lower = Figures.percent(BigDecimal.valueOf(earlier.mtbf().minus(latest.mtbf()).toSeconds()),
                BigDecimal.valueOf(earlier.mtbf().toSeconds()));
        List<LinkedRecord> records = failures.between(latest.equipmentId(),
                        windows.from().atStartOfDay(settings.timeZone()).toInstant(),
                        windows.to().plusDays(1).atStartOfDay(settings.timeZone()).toInstant()).stream()
                .filter(FailureSummary::equipmentStopped)
                .map(failure -> new LinkedRecord(RecordType.FAILURE_REPORT, failure.id(), failure.numberLabel(),
                        failure.category().label(), failure.failedAt()))
                .toList();
        String days = windows.days() + " days";
        return new Problem("It ran " + Figures.hoursText(now) + " between failures in the last " + days + ", "
                + Figures.plain(lower) + "% less than the " + Figures.hoursText(before) + " before.",
                new Evidence(List.of(
                        new Metric("MTBF, last " + days, now, "hours"),
                        new Metric("MTBF, " + days + " before", before, "hours"),
                        new Metric("Lower by", lower, "%"),
                        Metric.of("Failures, last " + days, latest.failures(), null),
                        Metric.of("Failures, " + days + " before", earlier.failures(), null)),
                        List.of(Metric.of("Lower by at least", thresholds.mtbfDeclinePercent(), "%"),
                                Metric.of("Failures in each period, at least", thresholds.minEventsPerWindow(), null)),
                        records));
    }

    /**
     * Without a failure there is no mean time between them, and that is the best result there is: then all of the
     * operating time counts, which is the least the figure can be.
     */
    @Override
    public Comparison compare(UUID equipmentId, ReviewPeriods periods) {
        EquipmentFigures before = figures(equipmentId, periods.before()).orElse(null);
        EquipmentFigures after = figures(equipmentId, periods.after()).orElse(null);
        if (before == null || after == null || before.operating().isZero() || after.operating().isZero()) {
            return Comparison.notMeasured(MEASURE, "The equipment did not run in both periods.");
        }
        return new Comparison(MEASURE, "hours", Figures.hours(atLeast(before)), Figures.hours(atLeast(after)),
                Better.HIGHER, after.mtbf() == null
                        ? "It did not fail in the period after; all of its operating time is counted." : null);
    }

    private Optional<EquipmentFigures> figures(UUID equipmentId, Days days) {
        return reliability.between(days.from(), days.to(), equipmentId);
    }

    private static Duration atLeast(EquipmentFigures figures) {
        return figures.mtbf() == null ? figures.operating() : figures.mtbf();
    }
}
