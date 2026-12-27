package com.workix.recommendation.internal.service;

import com.workix.equipment.Criticality;
import com.workix.inventory.CriticalSpares;
import com.workix.inventory.CriticalSpares.SpareStock;
import com.workix.inventory.DraftPurchaseRequests;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Comparison;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.Evidence.RecordType;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import com.workix.recommendation.internal.domain.ReviewPeriods;
import com.workix.recommendation.internal.domain.ReviewPeriods.Days;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * CRITICAL_STOCK_LOW (FR-10): less of a critical spare is available than its minimum stock. Accepting it creates a
 * draft purchase request (US-13.3); without {@link DraftPurchaseRequests} (US-09.4) it is only acknowledged. Either
 * way it is completed once enough is in stock again.
 * <p>
 * A part has no equipment whose criticality could count, so a critical spare counts like High equipment, and like
 * Critical equipment when nothing at all is available.
 */
@Component
class CriticalStockRule implements RuleCheck {

    private final CriticalSpares spares;
    private final ObjectProvider<DraftPurchaseRequests> purchaseRequests;
    private final OrganizationSettingsLookup settings;

    CriticalStockRule(CriticalSpares spares, ObjectProvider<DraftPurchaseRequests> purchaseRequests,
            OrganizationSettingsLookup settings) {
        this.spares = spares;
        this.purchaseRequests = purchaseRequests;
        this.settings = settings;
    }

    @Override
    public RecommendationRule rule() {
        return RecommendationRule.CRITICAL_STOCK_LOW;
    }

    @Override
    public Collection<UUID> candidates() {
        return spares.belowMinimum().stream().map(SpareStock::id).toList();
    }

    @Override
    public Optional<Finding> check(UUID partId) {
        return spares.find(partId).filter(SpareStock::belowMinimum).map(this::finding);
    }

    private Finding finding(SpareStock part) {
        boolean none = part.available().signum() <= 0;
        Metric minimum = new Metric("Minimum stock", part.minimumStock(), part.unit());
        return new Finding(Finding.priority(rule(), none ? Criticality.CRITICAL : Criticality.HIGH),
                (none ? "None available" : "Only " + quantity(part.available(), part.unit()) + " available")
                        + ", the minimum is " + quantity(part.minimumStock(), part.unit()) + ".",
                new Evidence(
                        List.of(new Metric("Available", part.available(), part.unit()),
                                new Metric("On hand", part.onHand(), part.unit()),
                                new Metric("Reserved", part.reserved(), part.unit())),
                        List.of(minimum),
                        List.of(new LinkedRecord(RecordType.SPARE_PART, part.id(), part.partNumber(), part.name(),
                                null))));
    }

    private static String quantity(BigDecimal value, String unit) {
        return value.stripTrailingZeros().toPlainString() + " " + unit;
    }

    @Override
    public List<Work> startWork(UUID partId, Acceptance acceptance) {
        DraftPurchaseRequests requests = purchaseRequests.getIfAvailable();
        if (requests == null) {
            return List.of();
        }
        return spares.find(partId).filter(part -> part.toOrder().signum() > 0)
                .map(part -> new Work(ActionType.PURCHASE_REQUEST, requests.create(partId, part.toOrder(),
                        finding(part).summary(), acceptance.by())))
                .map(List::of).orElse(List.of());
    }

    @Override
    public Comparison compare(UUID partId, ReviewPeriods periods) {
        return Comparison.lowerIsBetter("Days with less than the minimum on hand", "days",
                days(partId, periods.before()), days(partId, periods.after()));
    }

    private BigDecimal days(UUID partId, Days days) {
        return BigDecimal.valueOf(spares.daysBelowMinimum(partId, days.from(), days.to(), settings.timeZone()));
    }

    @Override
    public boolean acknowledgedOnly() {
        return true;
    }
}
