package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.EffectivenessOutcome;
import com.workix.failureanalysis.internal.domain.EffectivenessCheck;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.service.EffectivenessService;
import com.workix.failureanalysis.internal.service.EffectivenessService.EffectivenessView;
import com.workix.failureanalysis.internal.web.InvestigationDtos.CoveredReport;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Whether an investigation solved the problem (US-10.6). Read only: the results come from the scheduled check. */
@RestController
@RequestMapping(ApiPaths.V1 + "/investigations/{id}/effectiveness")
@Tag(name = "Investigations")
class EffectivenessController {

    private final EffectivenessService effectiveness;

    EffectivenessController(EffectivenessService effectiveness) {
        this.effectiveness = effectiveness;
    }

    enum State {
        /** The investigation is not complete, so there is nothing to check yet. */
        NOT_COMPLETED,
        /** Complete; similar failures are being watched for. */
        WATCHING,
        /** No similar failure in the verification window. */
        PASSED
    }

    /** @param failure the similar failure that reopened the investigation; empty when it passed */
    record CheckResponse(EffectivenessOutcome outcome, Instant completedAt, Instant checkedAt,
            CoveredReport failure) {
    }

    /**
     * @param checkFrom  the first day it is checked, 30 days after the completion; empty while not complete
     * @param checkUntil the last day a similar failure counts, 90 days after the completion
     * @param checks     one result per completion that was checked, latest first
     */
    record EffectivenessResponse(State state, LocalDate checkFrom, LocalDate checkUntil,
            List<CheckResponse> checks) {

        static EffectivenessResponse of(EffectivenessView view) {
            State state = view.window() == null ? State.NOT_COMPLETED : view.passed() ? State.PASSED : State.WATCHING;
            return new EffectivenessResponse(state,
                    view.window() == null ? null : view.window().opensOn(),
                    view.window() == null ? null : view.window().closesOn(),
                    view.checks().stream().map(check -> of(check, view)).toList());
        }

        private static CheckResponse of(EffectivenessCheck check, EffectivenessView view) {
            FailureReport failure = check.getFailureReportId() == null ? null
                    : view.failures().get(check.getFailureReportId());
            return new CheckResponse(check.getOutcome(), check.getCompletedAt(), check.getCreatedAt(),
                    failure == null ? null : CoveredReport.of(failure));
        }
    }

    @GetMapping
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Whether the investigation solved the problem", description = """
            From 30 days after the completion a scheduled check looks for a similar failure since then (same \
            equipment and category, and same component when both name one). One found up to day 90 reopens the \
            investigation and is linked here; otherwise the check passes.""")
    EffectivenessResponse get(@PathVariable UUID id) {
        return EffectivenessResponse.of(effectiveness.get(id));
    }
}
