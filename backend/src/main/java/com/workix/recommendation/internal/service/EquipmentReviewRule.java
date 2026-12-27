package com.workix.recommendation.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.failureanalysis.EquipmentInvestigations;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The rules that look at how a machine does over weeks or months (US-13.3). None of them points at one breakdown, so
 * accepting any of them opens an investigation of the equipment, linked to the recommendation (sub-task 13.3.4).
 */
abstract class EquipmentReviewRule implements RuleCheck {

    private final EquipmentCatalog equipment;
    private final EquipmentInvestigations investigations;

    EquipmentReviewRule(EquipmentCatalog equipment, EquipmentInvestigations investigations) {
        this.equipment = equipment;
        this.investigations = investigations;
    }

    /** @param summary the problem in one sentence */
    record Problem(String summary, Evidence evidence) {
    }

    /** What is wrong with this machine; empty when the rule's thresholds are not reached. */
    abstract Optional<Problem> find(UUID equipmentId);

    /** What the investigation is about, for example "Repairs take longer than before". */
    abstract String investigationSubject();

    @Override
    public final Optional<Finding> check(UUID equipmentId) {
        return equipment.find(equipmentId).filter(machine -> !machine.retired())
                .flatMap(machine -> find(equipmentId).map(problem -> new Finding(
                        Finding.priority(rule(), machine.criticality()), problem.summary(), problem.evidence())));
    }

    @Override
    public final List<Work> startWork(UUID equipmentId, Acceptance acceptance) {
        return List.of(new Work(ActionType.INVESTIGATION, investigations.open(equipmentId, investigationSubject(),
                acceptance.recommendationId(), acceptance.by())));
    }
}
