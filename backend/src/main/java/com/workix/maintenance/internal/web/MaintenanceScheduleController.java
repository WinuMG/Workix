package com.workix.maintenance.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.maintenance.internal.service.MaintenanceScheduleService;
import com.workix.maintenance.internal.service.MaintenanceScheduleService.ScheduleFilter;
import com.workix.maintenance.internal.web.MaintenanceScheduleDtos.CreateScheduleRequest;
import com.workix.maintenance.internal.web.MaintenanceScheduleDtos.ScheduleResponse;
import com.workix.maintenance.internal.web.MaintenanceScheduleDtos.UpdateScheduleRequest;
import com.workix.maintenance.internal.web.MaintenanceScheduleDtos.VersionRequest;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Preventive maintenance schedules (US-08.1) and the upcoming and overdue list (US-08.2). For maintenance managers
 * ({@code MAINTENANCE_PLAN_MANAGE}).
 */
@RestController
@Validated
@RequestMapping(ApiPaths.V1 + "/maintenance-schedules")
@Tag(name = "Preventive maintenance", description = "Schedules, due dates and preventive work orders (US-08.1, "
        + "US-08.2)")
class MaintenanceScheduleController {

    /** Soonest due first; the id makes the order total, so paging never repeats or skips a schedule. */
    private static final Sort DUE_ORDER = Sort.by(Sort.Order.asc("nextDueDate"), Sort.Order.asc("id"));

    private final MaintenanceScheduleService schedules;

    MaintenanceScheduleController(MaintenanceScheduleService schedules) {
        this.schedules = schedules;
    }

    @GetMapping
    @RequiresPermission(Permission.MAINTENANCE_PLAN_MANAGE)
    @Operation(summary = "List schedules", description = "Soonest due first.")
    PageResponse<ScheduleResponse> list(
            @Parameter(description = "Part of the title") @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID equipmentId,
            @Parameter(description = "Only active (true) or paused (false) schedules")
            @RequestParam(required = false) Boolean active,
            @ParameterObject Pageable pageable) {
        return PageResponse.of(schedules.list(new ScheduleFilter(q, equipmentId, active), dueOrder(pageable)),
                ScheduleResponse::of);
    }

    @GetMapping("/due")
    @RequiresPermission(Permission.MAINTENANCE_PLAN_MANAGE)
    @Operation(summary = "Upcoming and overdue preventive maintenance", description = """
            Active schedules due within the next `days` days (default 30) or overdue, soonest first. Overdue: the due \
            date plus the grace period has passed and the work is not done.""")
    PageResponse<ScheduleResponse> due(@RequestParam(defaultValue = "30") @Min(0) @Max(365) int days,
            @ParameterObject Pageable pageable) {
        return PageResponse.of(schedules.due(days, dueOrder(pageable)), ScheduleResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.MAINTENANCE_PLAN_MANAGE)
    @Operation(summary = "Get one schedule with its checklist and current work order")
    ScheduleResponse get(@PathVariable UUID id) {
        return ScheduleResponse.of(schedules.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.MAINTENANCE_PLAN_MANAGE)
    @Operation(summary = "Create a schedule", description = """
            Every n DAYS, WEEKS or MONTHS from the first due date. The due basis is FLOATING (completion + interval, \
            the default) or FIXED (previous due date + interval). Lead time and grace period default to the \
            organization's settings. Every n HOURS (US-08.3): due when the meter shows the reading at the last \
            completion plus n; nextDueDate is ignored and projected from the average daily usage of the last 30 days, \
            and the equipment needs a meter reading (422 EQUIPMENT_HAS_NO_METER). Retired equipment is rejected (422 \
            EQUIPMENT_RETIRED).""")
    ScheduleResponse create(@Valid @RequestBody CreateScheduleRequest request) {
        return ScheduleResponse.of(schedules.create(request.equipmentId(), request.toInput()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.MAINTENANCE_PLAN_MANAGE)
    @Operation(summary = "Change a schedule", description = "A work order that already exists keeps what it was "
            + "created with.")
    ScheduleResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateScheduleRequest request) {
        return ScheduleResponse.of(schedules.update(id, request.version(), request.toInput()));
    }

    @PostMapping("/{id}/pause")
    @RequiresPermission(Permission.MAINTENANCE_PLAN_MANAGE)
    @Operation(summary = "Pause a schedule", description = "It creates no work orders until it is resumed.")
    ScheduleResponse pause(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return ScheduleResponse.of(schedules.pause(id, request.version()));
    }

    @PostMapping("/{id}/resume")
    @RequiresPermission(Permission.MAINTENANCE_PLAN_MANAGE)
    @Operation(summary = "Resume a schedule", description = "Not for retired equipment (422 EQUIPMENT_RETIRED).")
    ScheduleResponse resume(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return ScheduleResponse.of(schedules.resume(id, request.version()));
    }

    @PostMapping("/{id}/work-order")
    @RequiresPermission(Permission.MAINTENANCE_PLAN_MANAGE)
    @Operation(summary = "Create the work order now", description = """
            Creates the current cycle's preventive work order without waiting for the daily job, with the checklist \
            copied and the priority calculated. One open order per schedule: 422 WORK_ORDER_ALREADY_OPEN while it \
            has one; 422 SCHEDULE_INACTIVE when paused.""")
    ScheduleResponse createWorkOrder(@PathVariable UUID id) {
        return ScheduleResponse.of(schedules.createWorkOrderNow(id));
    }

    private static Pageable dueOrder(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), DUE_ORDER);
    }
}
