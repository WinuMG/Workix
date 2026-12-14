package com.workix.audit.internal;

import com.workix.audit.internal.AuditLog.Filter;
import com.workix.audit.internal.AuditLog.StoredEntry;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Reading the audit trail (US-14.1). There is no endpoint that changes or deletes entries. Newest first.
 */
@RestController
@Validated
@RequestMapping(ApiPaths.V1 + "/audit-log")
@Tag(name = "Audit log", description = "Append-only history of who did what (US-14.1)")
class AuditLogController {

    private final AuditLog log;

    AuditLogController(AuditLog log) {
        this.log = log;
    }

    /**
     * @param changes changed fields: {@code {"status": {"before": "RUNNING", "after": "STOPPED"}}}
     * @param actorId empty for the system and for refused logins
     */
    record AuditEntryResponse(UUID id, Instant occurredAt, UUID actorId, String entityType, UUID entityId,
            String action, Map<String, Object> changes, Map<String, Object> details, String ipAddress,
            String requestId) {

        static AuditEntryResponse of(StoredEntry entry) {
            return new AuditEntryResponse(entry.id(), entry.occurredAt(), entry.actorId(), entry.entityType(),
                    entry.entityId(), entry.action(), entry.changes(), entry.details(), entry.ipAddress(),
                    entry.requestId());
        }
    }

    @GetMapping
    @RequiresPermission(Permission.AUDIT_READ)
    @Operation(summary = "Search the audit log")
    PageResponse<AuditEntryResponse> list(
            @Parameter(description = "For example EQUIPMENT, WORK_ORDER, USER") @RequestParam(required = false)
            String entityType,
            @RequestParam(required = false) UUID entityId,
            @RequestParam(required = false) UUID actorId,
            @Parameter(description = "For example STATUS_CHANGED, LOGIN_FAILED") @RequestParam(required = false)
            String action,
            @Parameter(description = "From this time on (inclusive)") @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @Parameter(description = "Before this time (exclusive)") @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        Filter filter = new Filter(blankToNull(entityType), entityId, actorId, blankToNull(action), from, to);
        return PageResponse.of(new PageImpl<>(log.search(filter, page, size), PageRequest.of(page, size),
                log.count(filter)), AuditEntryResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.AUDIT_READ)
    @Operation(summary = "Get one audit entry")
    AuditEntryResponse get(@PathVariable UUID id) {
        return log.find(id).map(AuditEntryResponse::of).orElseThrow(() -> NotFoundException.of("Audit entry", id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(java.util.Locale.ROOT);
    }
}
