package com.workix.recommendation.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.failureanalysis.RepeatFailures;
import com.workix.failureanalysis.RepeatFailures.Failure;
import com.workix.failureanalysis.RepeatFailures.RepeatFailure;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.Metric;
import com.workix.recommendation.internal.domain.Evidence.RecordType;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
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
    private final EquipmentCatalog equipment;

    RepeatFailureRule(RepeatFailures failures, EquipmentCatalog equipment) {
        this.failures = failures;
        this.equipment = equipment;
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
    public List<Work> startWork(UUID equipmentId, UUID acceptedBy) {
        return failures.of(equipmentId).stream()
                .map(kind -> failures.ensureInvestigation(equipmentId, kind.category(), acceptedBy))
                .flatMap(Optional::stream).map(id -> new Work(ActionType.INVESTIGATION, id)).toList();
    }
}
