package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.CapaActionStatus;
import com.workix.failureanalysis.CapaActionType;
import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReportStatus;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.InvestigationTrigger;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.failureanalysis.internal.domain.CapaAction;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.Investigation.Why;
import com.workix.failureanalysis.internal.domain.InvestigationFinding;
import com.workix.failureanalysis.internal.domain.InvestigationWhy;
import com.workix.failureanalysis.internal.domain.RepeatFailureAlert;
import com.workix.failureanalysis.internal.service.CapaService.ActionInput;
import com.workix.failureanalysis.internal.service.CapaService.ActionView;
import com.workix.failureanalysis.internal.service.InvestigationService.InvestigationView;
import com.workix.failureanalysis.internal.service.InvestigationService.ListItem;
import com.workix.failureanalysis.internal.service.InvestigationService.Summary;
import com.workix.failureanalysis.internal.web.FailureReportDtos.EquipmentReference;
import com.workix.failureanalysis.internal.web.FailureReportDtos.PersonReference;
import com.workix.identity.UserDirectory.UserSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Request and response bodies of the investigation (US-10.2, US-10.3) and CAPA (US-10.4) APIs. */
final class InvestigationDtos {

    private InvestigationDtos() {
    }

    /**
     * Opens an investigation of a failure by hand.
     *
     * @param investigatorId optional: assign it at once
     * @param dueDate        optional: 14 days after the failure when empty
     */
    record OpenInvestigationRequest(@NotNull UUID failureReportId, UUID investigatorId, LocalDate dueDate) {
    }

    record AssignmentRequest(@NotNull UUID investigatorId, @NotNull LocalDate dueDate, @NotNull Long version) {
    }

    record FindingRequest(@NotBlank @Size(max = 2000) String text) {
    }

    record WhyStep(@NotBlank @Size(max = 500) String question, @NotBlank @Size(max = 1000) String answer) {
    }

    /**
     * The 5 Whys chain in order, replacing the one saved before.
     *
     * @param rootCauseIndex the zero-based step that is the root cause; empty while still a draft
     */
    record WhysRequest(
            @NotEmpty @Size(max = Investigation.MAX_WHYS) List<@Valid @NotNull WhyStep> steps,
            @Min(0) @Max(Investigation.MAX_WHYS - 1) Integer rootCauseIndex,
            @NotNull Long version) {

        List<Why> toWhys() {
            return steps.stream().map(step -> new Why(step.question(), step.answer())).toList();
        }
    }

    /** @param rootCauseSummary empty takes the answer of the root cause step */
    record CompleteRequest(@NotNull RootCauseCategory rootCauseCategory, @Size(max = 1000) String rootCauseSummary,
            @NotNull Long version) {
    }

    record ReasonRequest(@NotBlank @Size(max = 500) String reason, @NotNull Long version) {
    }

    /** @param ownerId empty: the caller owns it */
    record ActionRequest(@NotNull UUID investigationId, @NotNull CapaActionType type,
            @NotBlank @Size(max = 1000) String description, UUID ownerId, @NotNull LocalDate dueDate) {

        ActionInput toInput() {
            return new ActionInput(type, description, ownerId, dueDate);
        }
    }

    record UpdateActionRequest(@NotNull CapaActionType type, @NotBlank @Size(max = 1000) String description,
            @NotNull UUID ownerId, @NotNull LocalDate dueDate, @NotNull Long version) {

        ActionInput toInput() {
            return new ActionInput(type, description, ownerId, dueDate);
        }
    }

    record VersionRequest(@NotNull Long version) {
    }

    record DoneRequest(@Size(max = 1000) String note, @NotNull Long version) {
    }

    /** @param effective whether the action worked; when not, it opens again and its investigation is reopened */
    record VerifyRequest(@NotNull Boolean effective, @Size(max = 1000) String note, @NotNull Long version) {
    }

    /**
     * @param category the kind of failure; empty when a recommendation led to it, then {@code subject} says what is
     *                 investigated
     * @param overdue  past its due date and still to be done
     */
    record InvestigationSummaryResponse(String numberLabel, UUID id, InvestigationStatus status,
            InvestigationTrigger trigger, FailureCategory category, String subject, EquipmentReference equipment,
            PersonReference investigator, LocalDate dueDate, boolean overdue, Instant createdAt, long version) {

        static InvestigationSummaryResponse of(ListItem item) {
            Investigation investigation = item.investigation();
            return new InvestigationSummaryResponse(Investigation.formatNumber(investigation.getNumber()),
                    investigation.getId(), investigation.getStatus(), investigation.getTrigger(),
                    investigation.getCategory(), investigation.getSubject(), EquipmentReference.of(item.equipment()),
                    PersonReference.of(investigation.getInvestigatorId(), item.people()), investigation.getDueDate(),
                    investigation.isOverdue(item.today()), investigation.getCreatedAt(), investigation.getVersion());
        }
    }

    record CountsResponse(long active, long overdue, long dueThisWeek) {

        static CountsResponse of(Summary summary) {
            return new CountsResponse(summary.active(), summary.overdue(), summary.dueThisWeek());
        }
    }

    record InvestigatorResponse(UUID id, String fullName, String email) {

        static InvestigatorResponse of(UserSummary user) {
            return new InvestigatorResponse(user.id(), user.fullName(), user.email());
        }
    }

    /** @param numberLabel for example {@code FR-000042} */
    record CoveredReport(UUID id, String numberLabel, Instant failedAt, String symptoms, FailureReportStatus status) {

        static CoveredReport of(FailureReport report) {
            return new CoveredReport(report.getId(), FailureReport.formatNumber(report.getNumber()),
                    report.getFailedAt(), report.getSymptoms(), report.getStatus());
        }
    }

    record WhyResponse(int position, String question, String answer, boolean rootCause) {

        static WhyResponse of(InvestigationWhy why) {
            return new WhyResponse(why.getPosition(), why.getQuestion(), why.getAnswer(), why.isRootCause());
        }
    }

    record FindingResponse(UUID id, String text, PersonReference author, Instant createdAt) {

        static FindingResponse of(InvestigationFinding finding, Map<UUID, UserSummary> people) {
            return new FindingResponse(finding.getId(), finding.getText(),
                    PersonReference.of(finding.getAuthorId(), people), finding.getCreatedAt());
        }
    }

    /** The repeat failure an investigation was opened for (US-10.1). */
    record AlertResponse(int failureCount, int threshold, int windowDays, Instant raisedAt) {

        static AlertResponse of(RepeatFailureAlert alert) {
            return new AlertResponse(alert.getFailureCount(), alert.getThreshold(), alert.getWindowDays(),
                    alert.getCreatedAt());
        }
    }

    /**
     * One corrective or preventive action.
     *
     * @param investigationNumber for example {@code INV-000042}
     * @param overdue             past its due date and not done
     */
    record ActionResponse(UUID id, UUID investigationId, String investigationNumber, CapaActionType type,
            String description, PersonReference owner, LocalDate dueDate, CapaActionStatus status, boolean overdue,
            Instant startedAt, Instant doneAt, PersonReference doneBy, String doneNote, Instant verifiedAt,
            PersonReference verifiedBy, String verificationNote, int ineffectiveCount, Instant createdAt,
            long version) {

        static ActionResponse of(CapaAction action, long investigationNumber, Map<UUID, UserSummary> people,
                LocalDate today) {
            return new ActionResponse(action.getId(), action.getInvestigationId(),
                    Investigation.formatNumber(investigationNumber), action.getType(), action.getDescription(),
                    PersonReference.of(action.getOwnerId(), people), action.getDueDate(), action.getStatus(),
                    action.isOverdue(today), action.getStartedAt(), action.getDoneAt(),
                    PersonReference.of(action.getDoneBy(), people), action.getDoneNote(), action.getVerifiedAt(),
                    PersonReference.of(action.getVerifiedBy(), people), action.getVerificationNote(),
                    action.getIneffectiveCount(), action.getCreatedAt(), action.getVersion());
        }

        static ActionResponse of(ActionView view) {
            return of(view.action(), view.investigationNumber(), view.people(), view.today());
        }
    }

    /**
     * One investigation with everything on its page.
     *
     * @param category         the kind of failure; empty when a recommendation led to it, then {@code subject} says
     *                         what is investigated
     * @param recommendationId the recommendation that led to it; empty for other triggers
     * @param reports          the failure reports it covers; they close only once it is complete
     * @param alert            the repeat failure it was opened for; empty for other triggers
     */
    record InvestigationResponse(UUID id, String numberLabel, InvestigationStatus status,
            InvestigationTrigger trigger, FailureCategory category, String subject, UUID recommendationId,
            EquipmentReference equipment, PersonReference investigator, Instant assignedAt, LocalDate dueDate,
            boolean overdue,
            RootCauseCategory rootCauseCategory, String rootCauseSummary, PersonReference completedBy,
            Instant completedAt, String cancellationReason, int reopenedCount, PersonReference openedBy,
            List<CoveredReport> reports, AlertResponse alert, List<WhyResponse> whys, List<FindingResponse> findings,
            List<ActionResponse> actions, Instant createdAt, Instant updatedAt, long version) {

        static InvestigationResponse of(InvestigationView view) {
            Investigation investigation = view.investigation();
            Map<UUID, UserSummary> people = view.people();
            return new InvestigationResponse(investigation.getId(),
                    Investigation.formatNumber(investigation.getNumber()), investigation.getStatus(),
                    investigation.getTrigger(), investigation.getCategory(), investigation.getSubject(),
                    investigation.getRecommendationId(), EquipmentReference.of(view.equipment()),
                    PersonReference.of(investigation.getInvestigatorId(), people), investigation.getAssignedAt(),
                    investigation.getDueDate(), investigation.isOverdue(view.today()),
                    investigation.getRootCauseCategory(), investigation.getRootCauseSummary(),
                    PersonReference.of(investigation.getCompletedBy(), people), investigation.getCompletedAt(),
                    investigation.getCancellationReason(), investigation.getReopenedCount(),
                    PersonReference.of(investigation.getOpenedBy(), people),
                    view.reports().stream().map(CoveredReport::of).toList(),
                    view.alerts().isEmpty() ? null : AlertResponse.of(view.alerts().getLast()),
                    view.whys().stream().map(WhyResponse::of).toList(),
                    view.findings().stream().map(finding -> FindingResponse.of(finding, people)).toList(),
                    view.actions().stream().map(action -> ActionResponse.of(action, investigation.getNumber(), people,
                            view.today())).toList(),
                    investigation.getCreatedAt(), investigation.getUpdatedAt(), investigation.getVersion());
        }
    }
}
