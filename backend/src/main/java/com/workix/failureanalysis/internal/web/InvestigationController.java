package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.internal.service.InvestigationService;
import com.workix.failureanalysis.internal.service.InvestigationService.InvestigationFilter;
import com.workix.failureanalysis.internal.web.InvestigationDtos.AssignmentRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.CompleteRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.CountsResponse;
import com.workix.failureanalysis.internal.web.InvestigationDtos.FindingRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.InvestigationResponse;
import com.workix.failureanalysis.internal.web.InvestigationDtos.InvestigationSummaryResponse;
import com.workix.failureanalysis.internal.web.InvestigationDtos.InvestigatorResponse;
import com.workix.failureanalysis.internal.web.InvestigationDtos.OpenInvestigationRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.ReasonRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.WhysRequest;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/investigations")
@Tag(name = "Investigations", description = "Failure investigations and 5 Whys (US-10.1 to US-10.3)")
class InvestigationController {

    private static final String WHO = " The investigator, or a maintenance manager (FAILURE_INVESTIGATE).";

    private final InvestigationService investigations;

    InvestigationController(InvestigationService investigations) {
        this.investigations = investigations;
    }

    @GetMapping
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "List investigations", description = """
            Newest first by default; sortable by dueDate, number and createdAt. Technicians see only the ones they \
            investigate or own an action in.""")
    PageResponse<InvestigationSummaryResponse> list(
            @RequestParam(name = "status", required = false) Set<InvestigationStatus> statuses,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) UUID equipmentId,
            @RequestParam(required = false) UUID investigatorId,
            @ParameterObject @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        InvestigationFilter filter = new InvestigationFilter(statuses, overdue, equipmentId, investigatorId);
        return PageResponse.of(investigations.list(filter, pageable), InvestigationSummaryResponse::of);
    }

    @GetMapping("/summary")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Count active, overdue and soon due investigations", description = "For the dashboard.")
    CountsResponse summary() {
        return CountsResponse.of(investigations.summary());
    }

    @GetMapping("/investigators")
    @RequiresPermission(Permission.FAILURE_INVESTIGATE)
    @Operation(summary = "Who investigations and actions can be given to")
    List<InvestigatorResponse> investigators() {
        return investigations.investigators().stream().map(InvestigatorResponse::of).toList();
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Get one investigation with its reports, 5 Whys, findings and actions")
    InvestigationResponse get(@PathVariable UUID id) {
        return InvestigationResponse.of(investigations.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.FAILURE_INVESTIGATE)
    @Operation(summary = "Open an investigation of a failure by hand", description = """
            409 ALREADY_INVESTIGATED when an investigation already covers the report. The report cannot close until \
            the investigation is complete.""")
    InvestigationResponse open(@Valid @RequestBody OpenInvestigationRequest request) {
        return InvestigationResponse.of(investigations.open(request.failureReportId(), request.investigatorId(),
                request.dueDate()));
    }

    @PutMapping("/{id}/assignment")
    @RequiresPermission(Permission.FAILURE_INVESTIGATE)
    @Operation(summary = "Assign an investigator and a due date")
    InvestigationResponse assign(@PathVariable UUID id, @Valid @RequestBody AssignmentRequest request) {
        return InvestigationResponse.of(investigations.assign(id, request.version(), request.investigatorId(),
                request.dueDate()));
    }

    @PostMapping("/{id}/findings")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Record a finding", description = WHO)
    InvestigationResponse addFinding(@PathVariable UUID id, @Valid @RequestBody FindingRequest request) {
        return InvestigationResponse.of(investigations.addFinding(id, request.text()));
    }

    @PutMapping("/{id}/whys")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Save the 5 Whys chain and mark its root cause", description = """
            Replaces the chain: 1 to 7 steps in order, at most one root cause.""" + WHO)
    InvestigationResponse saveWhys(@PathVariable UUID id, @Valid @RequestBody WhysRequest request) {
        return InvestigationResponse.of(investigations.saveWhys(id, request.version(), request.toWhys(),
                request.rootCauseIndex()));
    }

    @PostMapping("/{id}/complete")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Complete the investigation", description = """
            Needs a marked root cause, its category, at least one action and every action done \
            (422 INVESTIGATION_INCOMPLETE). The failure reports it covers can then close.""" + WHO)
    InvestigationResponse complete(@PathVariable UUID id, @Valid @RequestBody CompleteRequest request) {
        return InvestigationResponse.of(investigations.complete(id, request.version(), request.rootCauseCategory(),
                request.rootCauseSummary()));
    }

    @PostMapping("/{id}/reopen")
    @RequiresPermission(Permission.FAILURE_INVESTIGATE)
    @Operation(summary = "Reopen a completed investigation")
    InvestigationResponse reopen(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
        return InvestigationResponse.of(investigations.reopen(id, request.version(), request.reason()));
    }

    @PostMapping("/{id}/cancel")
    @RequiresPermission(Permission.FAILURE_INVESTIGATE)
    @Operation(summary = "Cancel an investigation opened by mistake", description = """
            Only manual ones; required ones must be completed (422 INVESTIGATION_REQUIRED).""")
    InvestigationResponse cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
        return InvestigationResponse.of(investigations.cancel(id, request.version(), request.reason()));
    }
}
