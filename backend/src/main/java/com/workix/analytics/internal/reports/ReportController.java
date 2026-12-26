package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.reports.ReportDtos.ExportRequest;
import com.workix.analytics.internal.reports.ReportDtos.ExportResponse;
import com.workix.failureanalysis.CapaActionStatus;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/reports")
@Tag(name = "Reports", description = """
        Reports as CSV or PDF files (US-12.3, US-12.4). from and to are days in the factory's time zone, both \
        inclusive; without them a report covers the last 30 days. For capa-status they are due dates, and without \
        them it has every action. A filter the report does not have is 422 REPORT_FILTER_NOT_SUPPORTED: downtime has \
        equipmentId and departmentId, inventory-movements partId, capa-status equipmentId and status, the others \
        equipmentId.""")
class ReportController {

    private final ReportService reports;
    private final ReportFileStore store;

    ReportController(ReportService reports, ReportFileStore store) {
        this.reports = reports;
        this.store = store;
    }

    @GetMapping("/{type}")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Download a report", description = """
            Up to 50,000 rows; a larger report is 422 REPORT_TOO_LARGE and can be requested with \
            POST /reports/exports.""")
    @ApiResponse(responseCode = "200", description = "The file", content = {
            @Content(mediaType = "text/csv", schema = @Schema(type = "string")),
            @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary"))})
    void download(
            @Parameter(schema = @Schema(type = "string", allowableValues = {"equipment-history", "downtime",
                    "maintenance-performance", "inventory-movements", "capa-status"}))
            @PathVariable String type,
            @RequestParam(defaultValue = "csv") @Pattern(regexp = "(?i)csv|pdf", message = "must be csv or pdf")
            String format,
            @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) UUID equipmentId, @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) UUID partId, @RequestParam(required = false) CapaActionStatus status,
            HttpServletResponse response) throws IOException {
        ReportParameters parameters = new ReportParameters(from, to, equipmentId, departmentId, partId, status);
        try (ReportFile file = reports.make(ReportType.fromPath(type), parameters, ReportFormat.of(format))) {
            startFile(response, file.format(), file.name(), file.size());
            Files.copy(file.path(), response.getOutputStream());
        }
    }

    @PostMapping("/exports")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Request a report file made in the background", description = """
            For reports of any size. Whoever asked is notified when the file is ready; it can be downloaded for 7 \
            days. 422 TOO_MANY_EXPORTS while waiting for 5 files already.""")
    ExportResponse request(@Valid @RequestBody ExportRequest request) {
        return ExportResponse.of(reports.request(request.type(), request.parameters(), request.format()));
    }

    @GetMapping("/exports")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "List my report files", description = "Those made in the background, newest first.")
    PageResponse<ExportResponse> list(@ParameterObject Pageable pageable) {
        return PageResponse.of(reports.exports(pageable), ExportResponse::of);
    }

    @GetMapping("/exports/{id}")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "One of my report files", description = "Another user's is 404.")
    ExportResponse get(@PathVariable UUID id) {
        return ExportResponse.of(reports.export(id));
    }

    @GetMapping("/exports/{id}/file")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Download one of my report files", description = "422 EXPORT_NOT_READY until it is ready.")
    @ApiResponse(responseCode = "200", description = "The file", content = {
            @Content(mediaType = "text/csv", schema = @Schema(type = "string")),
            @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary"))})
    void file(@PathVariable UUID id, HttpServletResponse response) throws IOException {
        ReportExport export = reports.readyExport(id);
        startFile(response, export.getFormat(), export.getFileName(), export.getFileSize());
        store.copyTo(id, response.getOutputStream());
    }

    private static void startFile(HttpServletResponse response, ReportFormat format, String name, long size) {
        response.setContentType(format.contentType());
        response.setContentLengthLong(size);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(name).build().toString());
    }
}
