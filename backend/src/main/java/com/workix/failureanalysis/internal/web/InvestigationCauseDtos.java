package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.CauseStatus;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.failureanalysis.internal.domain.InvestigationCause;
import com.workix.failureanalysis.internal.service.FishboneService.CauseView;
import com.workix.failureanalysis.internal.web.FailureReportDtos.PersonReference;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Request and response bodies of the fishbone API (US-10.5). */
final class InvestigationCauseDtos {

    private InvestigationCauseDtos() {
    }

    record AddCauseRequest(@NotNull UUID investigationId, @NotNull RootCauseCategory heading,
            @NotBlank @Size(max = 500) String description) {
    }

    record UpdateCauseRequest(@NotNull RootCauseCategory heading, @NotBlank @Size(max = 500) String description,
            @NotNull Long version) {
    }

    /**
     * @param status CONFIRMED, RULED_OUT, or POSSIBLE to take a review back
     * @param note   what the check showed; ignored for POSSIBLE
     */
    record ReviewCauseRequest(@NotNull CauseStatus status, @Size(max = 1000) String note, @NotNull Long version) {
    }

    /** @param reviewedBy empty while the cause was not checked */
    record CauseResponse(UUID id, UUID investigationId, RootCauseCategory heading, String description,
            CauseStatus status, String reviewNote, PersonReference reviewedBy, Instant reviewedAt,
            PersonReference createdBy, Instant createdAt, long version) {

        static CauseResponse of(CauseView view) {
            InvestigationCause cause = view.cause();
            return new CauseResponse(cause.getId(), cause.getInvestigationId(), cause.getHeading(),
                    cause.getDescription(), cause.getStatus(), cause.getReviewNote(),
                    PersonReference.of(cause.getReviewedBy(), view.people()), cause.getReviewedAt(),
                    PersonReference.of(cause.getCreatedBy(), view.people()), cause.getCreatedAt(),
                    cause.getVersion());
        }
    }
}
