package com.workix.analytics.internal.reports;

import com.workix.failureanalysis.CapaActionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** What the report endpoints receive and return. */
final class ReportDtos {

    private ReportDtos() {
    }

    record ExportRequest(
            @NotNull @Schema(type = "string", example = "equipment-history", allowableValues = {
                    "equipment-history", "downtime", "maintenance-performance", "inventory-movements", "capa-status"})
            ReportType type,
            @NotNull @Schema(type = "string", example = "csv", allowableValues = {"csv", "pdf"})
            ReportFormat format,
            LocalDate from,
            LocalDate to,
            UUID equipmentId,
            @Schema(description = "Only for the downtime report.") UUID departmentId,
            @Schema(description = "Only for the inventory movements.") UUID partId,
            @Schema(description = "Only for the CAPA status report.") CapaActionStatus status) {

        ReportParameters parameters() {
            return new ReportParameters(from, to, equipmentId, departmentId, partId, status);
        }
    }

    /**
     * @param summary   what the file is about, in words
     * @param expiresAt when the file is deleted; empty while it is being made
     * @param fileName  this and the next two are empty until the file is ready
     */
    record ExportResponse(UUID id, @Schema(type = "string", example = "equipment-history") ReportType type,
            String title, @Schema(type = "string", example = "csv") ReportFormat format, String summary,
            ReportExport.Status status, Instant requestedAt, Instant finishedAt, Instant expiresAt, String fileName,
            Long fileSize, Long rowCount) {

        static ExportResponse of(ReportExport export) {
            return new ExportResponse(export.getId(), export.getType(), export.getType().title(), export.getFormat(),
                    export.getSummary(), export.getStatus(), export.getRequestedAt(), export.getFinishedAt(),
                    export.getExpiresAt(), export.getFileName(), export.getFileSize(), export.getRowCount());
        }
    }
}
