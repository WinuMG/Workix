package com.workix.recommendation.internal.service;

import com.workix.analytics.ReliabilityFigures;
import com.workix.analytics.ReliabilityFigures.EquipmentFigures;
import com.workix.equipment.EquipmentCatalog;
import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.RecommendationThresholds;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Compares a reliability figure of the last days, 90 by default, with that of as many days before (FR-10). Both periods
 * are whole days in the factory's time zone and the last one ends yesterday, so the result is the same all day long.
 */
abstract class ReliabilityTrendRule extends EquipmentReviewRule {

    private final ReliabilityFigures reliability;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    ReliabilityTrendRule(EquipmentCatalog equipment, EquipmentInvestigations investigations,
            ReliabilityFigures reliability, OrganizationSettingsLookup settings, Clock clock) {
        super(equipment, investigations);
        this.reliability = reliability;
        this.settings = settings;
        this.clock = clock;
    }

    /** The last days and the ones before them. */
    record Windows(LocalDate earlierFrom, LocalDate from, LocalDate to, int days) {

        LocalDate earlierTo() {
            return from.minusDays(1);
        }
    }

    /** Whether the figure got worse by the organization's percentage, with enough events in both periods to compare. */
    abstract boolean worse(EquipmentFigures earlier, EquipmentFigures latest, RecommendationThresholds thresholds);

    abstract Problem describe(EquipmentFigures earlier, EquipmentFigures latest, Windows windows,
            RecommendationThresholds thresholds);

    @Override
    public final Collection<UUID> candidates() {
        RecommendationThresholds thresholds = settings.recommendationThresholds();
        Windows windows = windows(thresholds);
        Map<UUID, EquipmentFigures> earlier = reliability.between(windows.earlierFrom(), windows.earlierTo()).stream()
                .collect(Collectors.toMap(EquipmentFigures::equipmentId, Function.identity()));
        return reliability.between(windows.from(), windows.to()).stream()
                .filter(latest -> earlier.containsKey(latest.equipmentId())
                        && worse(earlier.get(latest.equipmentId()), latest, thresholds))
                .map(EquipmentFigures::equipmentId).toList();
    }

    @Override
    final Optional<Problem> find(UUID equipmentId) {
        RecommendationThresholds thresholds = settings.recommendationThresholds();
        Windows windows = windows(thresholds);
        EquipmentFigures latest = reliability.between(windows.from(), windows.to(), equipmentId).orElse(null);
        EquipmentFigures earlier = reliability.between(windows.earlierFrom(), windows.earlierTo(), equipmentId)
                .orElse(null);
        return latest == null || earlier == null || !worse(earlier, latest, thresholds) ? Optional.empty()
                : Optional.of(describe(earlier, latest, windows, thresholds));
    }

    /** By then the last period no longer contains a day before the work was done. */
    @Override
    public final LocalDate quietUntil(LocalDate completedOn) {
        return completedOn.plusDays(settings.recommendationThresholds().comparisonWindowDays() + 1L);
    }

    private Windows windows(RecommendationThresholds thresholds) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), settings.timeZone());
        int days = thresholds.comparisonWindowDays();
        return new Windows(today.minusDays(2L * days), today.minusDays(days), today.minusDays(1), days);
    }
}
