package com.workix.recommendation.internal.service;

import com.workix.analytics.ReliabilityFigures;
import com.workix.analytics.ReliabilityFigures.EquipmentFigures;
import com.workix.equipment.EquipmentCatalog;
import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.ReviewPeriods;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * HIGH_DOWNTIME_COST (FR-10, US-13.3): the unplanned downtime of one machine cost more in a calendar month than the
 * organization accepts. Without an amount in the settings the rule is off.
 * <p>
 * It looks at this month so far and, when that is within the limit, at the month before: what happened on its last day
 * still counts, and a recommendation does not vanish on the 1st before anyone could decide.
 */
@Component
class HighDowntimeCostRule extends EquipmentReviewRule {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    private final ReliabilityFigures reliability;
    private final DowntimeEvidence downtime;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    HighDowntimeCostRule(EquipmentCatalog equipment, EquipmentInvestigations investigations,
            ReliabilityFigures reliability, DowntimeEvidence downtime, OrganizationSettingsLookup settings,
            Clock clock) {
        super(equipment, investigations);
        this.reliability = reliability;
        this.downtime = downtime;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    public RecommendationRule rule() {
        return RecommendationRule.HIGH_DOWNTIME_COST;
    }

    @Override
    String investigationSubject() {
        return "Its downtime costs too much";
    }

    @Override
    public Collection<UUID> candidates() {
        BigDecimal limit = limit();
        Set<UUID> found = new LinkedHashSet<>();
        if (limit != null) {
            for (YearMonth month : months()) {
                reliability.between(month.atDay(1), month.atEndOfMonth()).stream()
                        .filter(figures -> figures.downtimeCost().compareTo(limit) > 0)
                        .map(EquipmentFigures::equipmentId).forEach(found::add);
            }
        }
        return found;
    }

    @Override
    Optional<Problem> find(UUID equipmentId) {
        BigDecimal limit = limit();
        if (limit == null) {
            return Optional.empty();
        }
        for (YearMonth month : months()) {
            EquipmentFigures figures = reliability.between(month.atDay(1), month.atEndOfMonth(), equipmentId)
                    .orElse(null);
            if (figures != null && figures.downtimeCost().compareTo(limit) > 0) {
                return Optional.of(describe(figures, month, limit));
            }
        }
        return Optional.empty();
    }

    private Problem describe(EquipmentFigures figures, YearMonth month, BigDecimal limit) {
        String name = MONTH.format(month);
        String currency = figures.currency();
        return new Problem("Its unplanned downtime in " + name + " cost " + money(figures.downtimeCost(), currency)
                + ", the limit is " + money(limit, currency) + ".",
                new Evidence(List.of(
                        new Metric("Downtime cost, " + name, figures.downtimeCost(), currency),
                        new Metric("Unplanned downtime, " + name, Figures.hours(figures.unplanned()), "hours")),
                        List.of(new Metric("Cost in a month, more than", limit, currency)),
                        downtime.breakdowns(figures.equipmentId(), month.atDay(1), month.atEndOfMonth())));
    }

    private static String money(BigDecimal amount, String currency) {
        return String.format(Locale.ENGLISH, "%,.2f %s", amount, currency);
    }

    /** By then the month before is the first one that began after the work was done. */
    @Override
    public LocalDate quietUntil(LocalDate completedOn) {
        return YearMonth.from(completedOn).plusMonths(2).atDay(1);
    }

    @Override
    public Comparison compare(UUID equipmentId, ReviewPeriods periods) {
        EquipmentFigures before = figures(equipmentId, periods.before());
        EquipmentFigures after = figures(equipmentId, periods.after());
        return before == null || after == null
                ? Comparison.notMeasured("Unplanned downtime cost", "The equipment was not in service in both periods.")
                : Comparison.lowerIsBetter("Unplanned downtime cost", after.currency(), before.downtimeCost(),
                        after.downtimeCost());
    }

    private EquipmentFigures figures(UUID equipmentId, ReviewPeriods.Days days) {
        return reliability.between(days.from(), days.to(), equipmentId).orElse(null);
    }

    private BigDecimal limit() {
        return settings.recommendationThresholds().monthlyDowntimeCostThreshold();
    }

    private List<YearMonth> months() {
        YearMonth current = YearMonth.from(LocalDate.ofInstant(clock.instant(), settings.timeZone()));
        return List.of(current, current.minusMonths(1));
    }
}
