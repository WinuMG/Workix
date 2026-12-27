package com.workix.recommendation.internal.web;

import com.workix.identity.UserDirectory.UserSummary;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.RecommendationSubject;
import com.workix.recommendation.internal.domain.ActionStatus;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Recommendation;
import com.workix.recommendation.internal.service.RecommendationService.RecommendationView;
import com.workix.recommendation.internal.service.RecommendationService.Subject;
import com.workix.recommendation.internal.service.RecommendationService.Summary;
import com.workix.recommendation.internal.service.RecommendationService.WorkView;
import com.workix.workorder.WorkOrderPriority;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the recommendation API (US-13.2). */
final class RecommendationDtos {

    private RecommendationDtos() {
    }

    /** @param note optional, for example when the work should happen */
    record AcceptRequest(@Size(max = 500) String note, @NotNull Long version) {
    }

    /** @param reason why the recommendation is not followed */
    record RejectRequest(@NotBlank @Size(max = 500) String reason, @NotNull Long version) {
    }

    /** @param code the asset code or part number; empty when it can no longer be found */
    record SubjectResponse(RecommendationSubject type, UUID id, String code, String name) {

        static SubjectResponse of(Subject subject) {
            return new SubjectResponse(subject.type(), subject.id(), subject.code(), subject.name());
        }
    }

    record PersonReference(UUID id, String fullName) {

        static PersonReference of(UUID id, UserSummary person) {
            return id == null ? null : new PersonReference(id, person == null ? null : person.fullName());
        }
    }

    /**
     * A work order or investigation it led to.
     *
     * @param numberLabel for example WO-000042 or INV-000042
     * @param workStatus  the work order's or investigation's own status
     * @param status      whether it is finished for the recommendation
     */
    record ActionResponse(UUID id, ActionType type, UUID targetId, String numberLabel, String workStatus,
            ActionStatus status, Instant finishedAt) {

        static ActionResponse of(WorkView view) {
            return new ActionResponse(view.action().getId(), view.action().getType(), view.action().getTargetId(),
                    view.label(), view.statusCode(), view.action().getStatus(), view.action().getFinishedAt());
        }
    }

    /**
     * One recommendation.
     *
     * @param numberLabel       for example REC-000042
     * @param summary           the problem in one sentence
     * @param evidence          the measured values, the thresholds they passed and the records behind them
     * @param evidenceUpdatedAt when the evidence last changed; it stays as it is from the decision on
     * @param reviewNote        the reason of a rejection, or the note of an acceptance
     * @param closingNote       why it expired
     * @param actions           the work it led to
     * @param mayReview         whether you may accept or reject it now
     */
    record RecommendationResponse(UUID id, String numberLabel, RecommendationRule rule, SubjectResponse subject,
            WorkOrderPriority priority, RecommendationStatus status, String summary, Evidence evidence,
            Instant generatedAt, Instant evidenceUpdatedAt, Instant reviewedAt, PersonReference reviewedBy,
            String reviewNote, Instant closedAt, String closingNote, List<ActionResponse> actions, boolean mayReview,
            long version) {

        static RecommendationResponse of(RecommendationView view) {
            Recommendation found = view.recommendation();
            return new RecommendationResponse(found.getId(), Recommendation.formatNumber(found.getNumber()),
                    found.getRule(), SubjectResponse.of(view.subject()), found.getPriority(), found.getStatus(),
                    found.getSummary(), found.getEvidence(), found.getGeneratedAt(), found.getEvidenceUpdatedAt(),
                    found.getReviewedAt(), PersonReference.of(found.getReviewedBy(), view.reviewer()),
                    found.getReviewNote(), found.getClosedAt(), found.getClosingNote(),
                    view.work().stream().map(ActionResponse::of).toList(), view.mayReview(), found.getVersion());
        }
    }

    /**
     * @param pending   waiting for a decision
     * @param urgent    of those, with High or Critical priority
     * @param accepted  accepted and not finished yet
     * @param lastRunAt when the rules last ran on everything; empty before the first night
     */
    record SummaryResponse(long pending, long urgent, long accepted, Instant lastRunAt) {

        static SummaryResponse of(Summary summary) {
            return new SummaryResponse(summary.pending(), summary.urgent(), summary.accepted(), summary.lastRunAt());
        }
    }
}
