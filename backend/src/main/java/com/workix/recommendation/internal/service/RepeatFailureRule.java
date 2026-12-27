package com.workix.recommendation.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.failureanalysis.EquipmentFailures;
import com.workix.failureanalysis.EquipmentFailures.FailureSummary;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.RepeatFailures;
import com.workix.failureanalysis.RepeatFailures.Failure;
import com.workix.failureanalysis.RepeatFailures.RepeatFailure;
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
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * REPEAT_FAILURE (FR-10): the same kind of failure happened on the equipment as often as the organization allows within
 * its window (US-10.1), and no completed investigation solved it. Accepting it leads to the investigation: the one that
 * is already open, or a new one.
 */
@Component
class RepeatFailureRule implements RuleCheck {

    private final RepeatFailures failures;
    private final EquipmentFailures reports;
    private final EquipmentCatalog equipment;
    private final OrganizationSettingsLookup settings;

    RepeatFailureRule(RepeatFailures failures, EquipmentFailures reports, EquipmentCatalog equipment,
            OrganizationSettingsLookup settings) {
        this.failures = failures;
        this.reports = reports;
        this.equipment = equipment;
        this.settings = settings;
    }

    @Override
    public RecommendationRule rule() {
        return RecommendationRule.REPEAT_FAILURE;
    }

    @Override
    public Collection<UUID> candidates() {
        return failures.equipmentIds();
    }

    @Override
    public Optional<Finding> check(UUID equipmentId) {
        List<RepeatFailure> repeated = failures.of(equipmentId);
        if (repeated.isEmpty()) {
            return Optional.empty();
        }
        return equipment.find(equipmentId).filter(machine -> !machine.retired())
                .map(machine -> new Finding(Finding.priority(rule(), machine.criticality()), summary(repeated),
                        evidence(repeated)));
    }

    /** For example "4 hydraulic failures and 3 electrical failures within 30 days." */
    private static String summary(List<RepeatFailure> repeated) {
        return repeated.stream().map(kind -> kind.failures().size() + " " + name(kind) + " failures")
                .collect(Collectors.joining(" and ")) + " within " + repeated.getFirst().windowDays() + " days.";
    }

    private static Evidence evidence(List<RepeatFailure> repeated) {
        List<Metric> metrics = repeated.stream()
                .map(kind -> Metric.of(kind.category().label() + " failures", kind.failures().size(), null)).toList();
        List<LinkedRecord> records = new ArrayList<>();
        for (RepeatFailure kind : repeated) {
            // Newest first: with many failures, the latest are the ones worth opening.
            kind.failures().stream().sorted(Comparator.comparing(Failure::failedAt).reversed())
                    .map(failure -> new LinkedRecord(RecordType.FAILURE_REPORT, failure.id(), failure.numberLabel(),
                            kind.category().label(), failure.failedAt()))
                    .forEach(records::add);
        }
        RepeatFailure any = repeated.getFirst();
        return new Evidence(metrics, List.of(Metric.of("Failures of the same kind", any.threshold(), null),
                Metric.of("Within", any.windowDays(), "days")), records);
    }

    private static String name(RepeatFailure kind) {
        return kind.category().label().toLowerCase(Locale.ROOT);
    }

    @Override
    public List<Work> startWork(UUID equipmentId, Acceptance acceptance) {
        return failures.of(equipmentId).stream()
                .map(kind -> failures.ensureInvestigation(equipmentId, kind.category(), acceptance.by()))
                .flatMap(Optional::stream).map(id -> new Work(ActionType.INVESTIGATION, id)).toList();
    }

    /** Only the kinds of failure that repeated before count: another problem says nothing about this work. */
    @Override
    public Comparison compare(UUID equipmentId, ReviewPeriods periods) {
        Map<FailureCategory, Long> before = counts(equipmentId, periods.before());
        Map<FailureCategory, Long> after = counts(equipmentId, periods.after());
        int threshold = settings.repeatFailureThreshold();
        Set<FailureCategory> repeated = before.entrySet().stream().filter(kind -> kind.getValue() >= threshold)
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        // The limit may have been lower then.
        Set<FailureCategory> kinds = repeated.isEmpty() ? before.keySet() : repeated;
        return Comparison.lowerIsBetter("Failures of the same kind", null, total(before, kinds), total(after, kinds));
    }

    private Map<FailureCategory, Long> counts(UUID equipmentId, Days days) {
        return reports.between(equipmentId, days.from().atStartOfDay(settings.timeZone()).toInstant(),
                        days.to().plusDays(1).atStartOfDay(settings.timeZone()).toInstant()).stream()
                .collect(Collectors.groupingBy(FailureSummary::category, Collectors.counting()));
    }

    private static BigDecimal total(Map<FailureCategory, Long> counts, Set<FailureCategory> kinds) {
        return BigDecimal.valueOf(kinds.stream().mapToLong(kind -> counts.getOrDefault(kind, 0L)).sum());
    }
}
