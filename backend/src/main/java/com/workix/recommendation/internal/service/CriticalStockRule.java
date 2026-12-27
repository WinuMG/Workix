package com.workix.recommendation.internal.service;

import com.workix.equipment.Criticality;
import com.workix.inventory.CriticalSpares;
import com.workix.inventory.CriticalSpares.SpareStock;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.Evidence.RecordType;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * CRITICAL_STOCK_LOW (FR-10): less of a critical spare is available than its minimum stock. The inventory manager
 * acknowledges it (US-13.2); it is completed once enough is in stock again.
 * <p>
 * A part has no equipment whose criticality could count, so a critical spare counts like High equipment, and like
 * Critical equipment when nothing at all is available.
 */
@Component
class CriticalStockRule implements RuleCheck {

    private final CriticalSpares spares;

    CriticalStockRule(CriticalSpares spares) {
        this.spares = spares;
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
    public List<Work> startWork(UUID partId, UUID acceptedBy) {
        return List.of();
    }

    @Override
    public boolean acknowledgedOnly() {
        return true;
    }
}
