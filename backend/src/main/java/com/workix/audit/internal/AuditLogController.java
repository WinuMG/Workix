package com.workix.audit.internal;

import com.workix.audit.internal.AuditLog.Filter;
import com.workix.audit.internal.AuditLog.StoredEntry;
import com.workix.audit.internal.AuditNames.NamedEntry;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reading the audit trail (US-14.1, US-14.2). There is no endpoint that changes or deletes entries. Newest first.
 */
@RestController
@Validated
@RequestMapping(ApiPaths.V1 + "/audit-log")
@Tag(name = "Audit log", description = "Append-only history of who did what (US-14.1, US-14.2)")
class AuditLogController {

    private final AuditLog log;
    private final AuditNames names;

    AuditLogController(AuditLog log, AuditNames names) {
        this.log = log;
        this.names = names;
    }

    /**
     * @param actorId    empty for the system and for refused logins
     * @param actorName  who that is
     * @param entityName what people call the record: {@code WO-000012}, an asset code, a person's name; empty when it
     *                   is not known
     * @param changes    changed fields: {@code {"status": {"before": "RUNNING", "after": "STOPPED"}}}
     * @param people     names of the users whose ids are in {@code changes} and {@code details}
     */
    record AuditEntryResponse(UUID id, Instant occurredAt, UUID actorId, String actorName, String entityType,
            UUID entityId, String entityName, String action, Map<String, Object> changes, Map<String, Object> details,
            Map<UUID, String> people, String ipAddress, String requestId) {

        static AuditEntryResponse of(NamedEntry named) {
            StoredEntry entry = named.entry();
            return new AuditEntryResponse(entry.id(), entry.occurredAt(), entry.actorId(), named.actorName(),
                    entry.entityType(), entry.entityId(), named.itemLabel(), entry.action(), entry.changes(),
                    entry.details(), named.people(), entry.ipAddress(), entry.requestId());
        }
    }

    /** @param active deactivated users keep their entries */
    record ActorResponse(UUID id, String fullName, String email, boolean active) {

        static ActorResponse of(UserSummary user) {
            return new ActorResponse(user.id(), user.fullName(), user.email(), user.active());
        }
    }

    @GetMapping
    @RequiresPermission(Permission.AUDIT_READ)
    @Operation(summary = "Search the audit log")
    PageResponse<AuditEntryResponse> list(
            @Parameter(description = "For example EQUIPMENT, WORK_ORDER, USER") @RequestParam(required = false)
            String entityType,
            @RequestParam(required = false) UUID entityId,
            @Parameter(description = "The record as people know it: WO-000012, FR-000003, or part of an asset code, "
                    + "a role code, a team's name or a schedule's title") @RequestParam(required = false) @Size(max = 100)
            String item,
            @RequestParam(required = false) UUID actorId,
            @Parameter(description = "For example STATUS_CHANGED, LOGIN_FAILED") @RequestParam(required = false)
            String action,
            @Parameter(description = "From this time on (inclusive)") @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @Parameter(description = "Before this time (exclusive)") @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        Filter filter = new Filter(blankToNull(entityType), entityId,
                item == null || item.isBlank() ? null : item, actorId, blankToNull(action), from, to);
        return PageResponse.of(new PageImpl<>(names.name(log.search(filter, page, size)), PageRequest.of(page, size),
                log.count(filter)), AuditEntryResponse::of);
    }

    @GetMapping("/actors")
    @RequiresPermission(Permission.AUDIT_READ)
    @Operation(summary = "Who the audit log can be filtered by", description = """
            Everyone with at least one entry, by name, deactivated users included.""")
    List<ActorResponse> actors() {
        return names.actors().stream().map(ActorResponse::of).toList();
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.AUDIT_READ)
    @Operation(summary = "Get one audit entry")
    AuditEntryResponse get(@PathVariable UUID id) {
        StoredEntry entry = log.find(id).orElseThrow(() -> NotFoundException.of("Audit entry", id));
        return AuditEntryResponse.of(names.name(List.of(entry)).getFirst());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(java.util.Locale.ROOT);
    }
}
