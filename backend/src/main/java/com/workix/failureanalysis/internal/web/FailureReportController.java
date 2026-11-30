package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.internal.service.FailureReportService;
import com.workix.failureanalysis.internal.web.FailureReportDtos.AssessmentRequest;
import com.workix.failureanalysis.internal.web.FailureReportDtos.FailureReportResponse;
import com.workix.failureanalysis.internal.web.FailureReportDtos.ReportBreakdownRequest;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/failures")
@Tag(name = "Breakdown reports", description = "Report a breakdown (US-06.1)")
class FailureReportController {

    private final FailureReportService reports;

    FailureReportController(FailureReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "List breakdown reports", description = "Newest first by default.")
    PageResponse<FailureReportResponse> list(
            @ParameterObject @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(reports.list(pageable), FailureReportResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Get one breakdown report")
    FailureReportResponse get(@PathVariable UUID id) {
        return FailureReportResponse.of(reports.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.BREAKDOWN_REPORT)
    @Operation(summary = "Report a breakdown", description = """
            Creates the report and its corrective work order with the priority calculated (FR-07). Retired equipment \
            is rejected (422 EQUIPMENT_RETIRED), so is a failure time in the future (422 FAILURE_TIME_IN_FUTURE).""")
    FailureReportResponse report(@Valid @RequestBody ReportBreakdownRequest request) {
        return FailureReportResponse.of(reports.report(request.toInput()));
    }

    @PutMapping("/{id}/assessment")
    @RequiresPermission(Permission.FAILURE_INVESTIGATE)
    @Operation(summary = "Confirm or correct severity, production impact and safety risk", description = """
            For the maintenance manager (US-06.1). A change recalculates the work order's priority.""")
    FailureReportResponse assess(@PathVariable UUID id, @Valid @RequestBody AssessmentRequest request) {
        return FailureReportResponse.of(reports.assess(id, request.version(), request.toRatings()));
    }
}
