package com.workix.workorder.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.workorder.internal.service.WorkOrderLifecycleService;
import com.workix.workorder.internal.web.WorkOrderDtos.CompleteRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.HoldRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.LaborRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.NoteRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.ReasonRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.TaskResultRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.VersionRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.WorkOrderResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The lifecycle actions of a work order (FR-04): explicit action endpoints, never a free status edit, so every
 * transition is validated and kept in the status history. Each answers with the whole order.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/work-orders/{id}")
@Tag(name = "Work order execution", description = "Execute (US-05.2), verify, reject and cancel (US-05.3) work orders")
class WorkOrderLifecycleController {

    private static final String LEAD_RULE = " Only the lead technician or a user who manages work orders (403).";

    private final WorkOrderLifecycleService lifecycle;

    WorkOrderLifecycleController(WorkOrderLifecycleService lifecycle) {
        this.lifecycle = lifecycle;
    }

    @PostMapping("/start")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Start the work", description = "ASSIGNED to IN_PROGRESS. Stopped equipment becomes "
            + "UNDER_MAINTENANCE." + LEAD_RULE)
    WorkOrderResponse start(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return WorkOrderResponse.of(lifecycle.start(id, request.version()));
    }

    @PostMapping("/hold")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Put the work on hold", description = "IN_PROGRESS to ON_HOLD with a reason; OTHER needs a "
            + "note (422 HOLD_NOTE_REQUIRED)." + LEAD_RULE)
    WorkOrderResponse hold(@PathVariable UUID id, @Valid @RequestBody HoldRequest request) {
        return WorkOrderResponse.of(lifecycle.hold(id, request.version(), request.reason(), request.note()));
    }

    @PostMapping("/resume")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Resume the work", description = "ON_HOLD to IN_PROGRESS." + LEAD_RULE)
    WorkOrderResponse resume(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return WorkOrderResponse.of(lifecycle.resume(id, request.version()));
    }

    @PutMapping("/tasks/{taskId}/result")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Record the result of a checklist task", description = "While IN_PROGRESS. NOT_DONE needs "
            + "a note (422 TASK_NOTE_REQUIRED)." + LEAD_RULE)
    WorkOrderResponse recordTaskResult(@PathVariable UUID id, @PathVariable UUID taskId,
            @Valid @RequestBody TaskResultRequest request) {
        return WorkOrderResponse.of(lifecycle.recordTaskResult(id, request.version(), taskId, request.result(),
                request.note()));
    }

    @PostMapping("/complete")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Complete the work", description = "IN_PROGRESS to COMPLETED. Needs work notes, parts used, "
            + "labor hours (422 LABOR_MISSING) and a result for every checklist task (422 CHECKLIST_INCOMPLETE)."
            + LEAD_RULE)
    WorkOrderResponse complete(@PathVariable UUID id, @Valid @RequestBody CompleteRequest request) {
        return WorkOrderResponse.of(lifecycle.complete(id, request.version(), request.workNotes(),
                request.partsUsed()));
    }

    @PostMapping("/labor")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Record labor hours", description = "While IN_PROGRESS or ON_HOLD. Technicians on the order "
            + "record their own hours; the lead or a manager records hours for anyone who is or was on the order.")
    WorkOrderResponse addLabor(@PathVariable UUID id, @Valid @RequestBody LaborRequest request) {
        return WorkOrderResponse.of(lifecycle.addLabor(id, request.technicianId(), request.workDate(),
                request.hours(), request.notes()));
    }

    @DeleteMapping("/labor/{laborId}")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Remove a labor entry", description = "While IN_PROGRESS or ON_HOLD, by whoever recorded it, "
            + "the lead technician or a manager.")
    WorkOrderResponse removeLabor(@PathVariable UUID id, @PathVariable UUID laborId) {
        return WorkOrderResponse.of(lifecycle.removeLabor(id, laborId));
    }

    @PostMapping("/notes")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Add a progress note", description = "By someone on the order or a manager, until the "
            + "order is closed or cancelled.")
    WorkOrderResponse addNote(@PathVariable UUID id, @Valid @RequestBody NoteRequest request) {
        return WorkOrderResponse.of(lifecycle.addNote(id, request.text()));
    }

    @PostMapping("/verify")
    @RequiresPermission(Permission.WORK_ORDER_CLOSE)
    @Operation(summary = "Verify and close", description = "COMPLETED to CLOSED; records who verified and when, and "
            + "announces MaintenanceCompleted.")
    WorkOrderResponse verify(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return WorkOrderResponse.of(lifecycle.verify(id, request.version()));
    }

    @PostMapping("/reject")
    @RequiresPermission(Permission.WORK_ORDER_CLOSE)
    @Operation(summary = "Reject the verification", description = "COMPLETED back to IN_PROGRESS for rework; a reason "
            + "is required.")
    WorkOrderResponse reject(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
        return WorkOrderResponse.of(lifecycle.reject(id, request.version(), request.reason()));
    }

    @PostMapping("/cancel")
    @RequiresPermission(Permission.WORK_ORDER_MANAGE)
    @Operation(summary = "Cancel", description = "OPEN, ASSIGNED or ON_HOLD to CANCELLED; a reason is required. Parts "
            + "issued to the order must first be returned or recorded as consumed (422 PARTS_NOT_SETTLED).")
    WorkOrderResponse cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
        return WorkOrderResponse.of(lifecycle.cancel(id, request.version(), request.reason()));
    }
}
