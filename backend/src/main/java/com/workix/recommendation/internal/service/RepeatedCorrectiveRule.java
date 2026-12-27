package com.workix.recommendation.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.RecommendationThresholds;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.Evidence.RecordType;
import com.workix.recommendation.internal.domain.ReviewPeriods;
import com.workix.recommendation.internal.domain.ReviewPeriods.Days;
import com.workix.workorder.CorrectiveOrders;
import com.workix.workorder.CorrectiveOrders.CorrectiveOrder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * REPEATED_CORRECTIVE (FR-10, US-13.3): 3 or more corrective work orders for the same equipment within 60 days, so its
 * preventive maintenance does not prevent enough. Cancelled orders do not count.
 */
@Component
class RepeatedCorrectiveRule extends EquipmentReviewRule {

    private final CorrectiveOrders orders;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    RepeatedCorrectiveRule(EquipmentCatalog equipment, EquipmentInvestigations investigations,
            CorrectiveOrders orders, OrganizationSettingsLookup settings, Clock clock) {
        super(equipment, investigations);
        this.orders = orders;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    public RecommendationRule rule() {
        return RecommendationRule.REPEATED_CORRECTIVE;
    }

    @Override
    String investigationSubject() {
        return "It needs corrective work again and again";
    }

    @Override
    public Collection<UUID> candidates() {
        RecommendationThresholds thresholds = settings.recommendationThresholds();
        return orders.equipmentWithAtLeast(thresholds.repeatedCorrectiveCount(), since(thresholds));
    }

    @Override
    Optional<Problem> find(UUID equipmentId) {
        RecommendationThresholds thresholds = settings.recommendationThresholds();
        // Up to and including this moment; the end is exclusive.
        List<CorrectiveOrder> found = orders.between(equipmentId, since(thresholds), clock.instant().plusSeconds(1));
        if (found.size() < thresholds.repeatedCorrectiveCount()) {
            return Optional.empty();
        }
        int days = thresholds.repeatedCorrectiveDays();
        return Optional.of(new Problem(found.size() + " corrective work orders within " + days + " days.",
                new Evidence(List.of(Metric.of("Corrective work orders", found.size(), null)),
                        List.of(Metric.of("At least", thresholds.repeatedCorrectiveCount(), "orders"),
                                Metric.of("Within", days, "days")),
                        found.stream().map(order -> new LinkedRecord(RecordType.WORK_ORDER, order.id(),
                                order.numberLabel(), order.title(), order.createdAt())).toList())));
    }

    /** By then only orders created after the work was done are counted. */
    @Override
    public LocalDate quietUntil(LocalDate completedOn) {
        return completedOn.plusDays(settings.recommendationThresholds().repeatedCorrectiveDays() + 1L);
    }

    @Override
    public Comparison compare(UUID equipmentId, ReviewPeriods periods) {
        return Comparison.lowerIsBetter("Corrective work orders", null, count(equipmentId, periods.before()),
                count(equipmentId, periods.after()));
    }

    private BigDecimal count(UUID equipmentId, Days days) {
        return BigDecimal.valueOf(orders.between(equipmentId,
                days.from().atStartOfDay(settings.timeZone()).toInstant(),
                days.to().plusDays(1).atStartOfDay(settings.timeZone()).toInstant()).size());
    }

    private Instant since(RecommendationThresholds thresholds) {
        return clock.instant().minus(Duration.ofDays(thresholds.repeatedCorrectiveDays()));
    }
}
