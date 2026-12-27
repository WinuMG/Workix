package com.workix.recommendation.internal.web;

import com.workix.identity.UserDirectory.UserSummary;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.RecommendationSubject;
import com.workix.recommendation.ReviewOutcome;
import com.workix.recommendation.internal.domain.ActionStatus;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Evidence;
import com.workix.recommendation.internal.domain.Recommendation;
import com.workix.recommendation.internal.domain.RecommendationReview;
import com.workix.recommendation.internal.service.RecommendationService.EffectView;
import com.workix.recommendation.internal.service.RecommendationService.RecommendationView;
import com.workix.recommendation.internal.service.RecommendationService.Subject;
import com.workix.recommendation.internal.service.RecommendationService.Summary;
import com.workix.recommendation.internal.service.RecommendationService.WorkView;
import com.workix.workorder.WorkOrderPriority;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the recommendation API (US-13.2, US-13.4). */
final class RecommendationDtos {

    private RecommendationDtos() {
    }

    /** @param note optional, for example when the work should happen */
    record AcceptRequest(@Size(max = 500) String note, @NotNull Long version) {
    }

    /** @param reason why the recommendation is not followed */
    record RejectRequest(@NotBlank @Size(max = 500) String reason, @NotNull Long version) {
    }

    /** @param outcome what the manager decides, also when the numbers suggest something else */
    record ConfirmEffectRequest(@NotNull ReviewOutcome outcome, @Size(max = 500) String note, @NotNull Long version) {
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
     * A work order, investigation or purchase request it led to.
     *
     * @param numberLabel for example WO-000042 or INV-000042
     * @param workStatus  its own status
     * @param status      whether it is finished for the recommendation
     */
    record ActionResponse(UUID id, ActionType type, UUID targetId, String numberLabel, String workStatus,
            ActionStatus status, Instant finishedAt) {

        static ActionResponse of(WorkView view) {
            return new ActionResponse(view.action().getId(), view.action().getType(), view.action().getTargetId(),
                    view.label(), view.statusCode(), view.action().getStatus(), view.action().getFinishedAt());
        }
    }

    /** Days, both inclusive, in the factory's time zone. */
    record PeriodResponse(LocalDate from, LocalDate to) {
    }

    /**
     * Whether a completed recommendation helped (US-13.4).
     *
     * @param dueOn         the day it is measured; everything else is empty until then
     * @param measure       what was compared, for example "Mean time between failures"
     * @param before        the value in the 90 days before it was found; empty, like {@code after}, when it could not
     *                      be measured
     * @param after         the value in the 90 days after it was completed
     * @param suggested     what the numbers suggest; empty when it could not be measured
     * @param note          what to know about the numbers, or why there are none
     * @param outcome       what a manager confirmed; empty until then
     */
    record EffectResponse(LocalDate dueOn, String measure, String unit, BigDecimal before, BigDecimal after,
            PeriodResponse beforePeriod, PeriodResponse afterPeriod, ReviewOutcome suggested, String note,
            ReviewOutcome outcome, Instant confirmedAt, PersonReference confirmedBy, String confirmationNote) {

        static EffectResponse of(EffectView view) {
            if (view == null) {
                return null;
            }
            RecommendationReview result = view.result();
            if (result == null) {
                return new EffectResponse(view.dueOn(), null, null, null, null, null, null, null, null, null, null,
                        null, null);
            }
            return new EffectResponse(null, result.getMeasure(), result.getUnit(), result.getBeforeValue(),
                    result.getAfterValue(), new PeriodResponse(result.getBeforeFrom(), result.getBeforeTo()),
                    new PeriodResponse(result.getAfterFrom(), result.getAfterTo()), result.getSuggestedOutcome(),
                    result.getNote(), result.getOutcome(), result.getConfirmedAt(),
                    PersonReference.of(result.getConfirmedBy(), view.confirmer()), result.getConfirmationNote());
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
     * @param effect            whether it helped; empty until it is completed
     * @param mayReview         whether you may accept or reject it now
     * @param mayConfirm        whether you may confirm its effect now
     */
    record RecommendationResponse(UUID id, String numberLabel, RecommendationRule rule, SubjectResponse subject,
            WorkOrderPriority priority, RecommendationStatus status, String summary, Evidence evidence,
            Instant generatedAt, Instant evidenceUpdatedAt, Instant reviewedAt, PersonReference reviewedBy,
            String reviewNote, Instant closedAt, String closingNote, List<ActionResponse> actions, EffectResponse effect,
            boolean mayReview, boolean mayConfirm, long version) {

        static RecommendationResponse of(RecommendationView view) {
            Recommendation found = view.recommendation();
            return new RecommendationResponse(found.getId(), Recommendation.formatNumber(found.getNumber()),
                    found.getRule(), SubjectResponse.of(view.subject()), found.getPriority(), found.getStatus(),
                    found.getSummary(), found.getEvidence(), found.getGeneratedAt(), found.getEvidenceUpdatedAt(),
                    found.getReviewedAt(), PersonReference.of(found.getReviewedBy(), view.reviewer()),
                    found.getReviewNote(), found.getClosedAt(), found.getClosingNote(),
                    view.work().stream().map(ActionResponse::of).toList(), EffectResponse.of(view.effect()),
                    view.mayReview(), view.mayConfirm(), found.getVersion());
        }
    }

    /**
     * @param pending   waiting for a decision
     * @param urgent    of those, with High or Critical priority
     * @param accepted  accepted and not finished yet
     * @param toConfirm completed, and the measured effect waits to be confirmed
     * @param lastRunAt when the rules last ran on everything; empty before the first night
     */
    record SummaryResponse(long pending, long urgent, long accepted, long toConfirm, Instant lastRunAt) {

        static SummaryResponse of(Summary summary) {
            return new SummaryResponse(summary.pending(), summary.urgent(), summary.accepted(), summary.toConfirm(),
                    summary.lastRunAt());
        }
    }
}
