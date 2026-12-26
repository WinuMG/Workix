package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReportStatus;
import com.workix.failureanalysis.internal.service.FailureReportService;
import com.workix.failureanalysis.internal.service.FailureReportService.ReportFilter;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/failures")
@Tag(name = "Breakdown reports", description = "Report a breakdown (US-06.1) and follow its repair (US-06.3)")
class FailureReportController {

    private final FailureReportService reports;

    FailureReportController(FailureReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "List breakdown reports", description = """
            Newest first by default; sortable by number, failedAt, createdAt and status. Repeat status or category to \
            match any of several values.""")
    PageResponse<FailureReportResponse> list(
            @RequestParam(name = "status", required = false) Set<FailureReportStatus> statuses,
            @RequestParam(name = "category", required = false) Set<FailureCategory> categories,
            @RequestParam(required = false) UUID equipmentId,
            @ParameterObject @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(reports.list(new ReportFilter(statuses, categories, equipmentId), pageable),
                FailureReportResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Get one breakdown report", description = """
            The status follows the corrective work order (US-06.3): REPORTED, IN_REPAIR, RESOLVED, CLOSED. A report \
            whose required investigation is OPEN stays RESOLVED after its work order is closed.""")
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
            For the maintenance manager (US-06.1). A change recalculates the work order's priority, and \
            severity or safety risk of 4 or more requires an investigation before the report closes.""")
    FailureReportResponse assess(@PathVariable UUID id, @Valid @RequestBody AssessmentRequest request) {
        return FailureReportResponse.of(reports.assess(id, request.version(), request.toRatings()));
    }
}
