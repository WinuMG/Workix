package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.DowntimeReason;
import com.workix.failureanalysis.internal.service.DowntimeService;
import com.workix.failureanalysis.internal.service.DowntimeService.DowntimeFilter;
import com.workix.failureanalysis.internal.web.DowntimeDtos.CloseDowntimeRequest;
import com.workix.failureanalysis.internal.web.DowntimeDtos.CreateDowntimeRequest;
import com.workix.failureanalysis.internal.web.DowntimeDtos.DowntimeResponse;
import com.workix.failureanalysis.internal.web.DowntimeDtos.SplitDowntimeRequest;
import com.workix.failureanalysis.internal.web.DowntimeDtos.SplitDowntimeResponse;
import com.workix.failureanalysis.internal.web.DowntimeDtos.UpdateDowntimeRequest;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/downtime")
@Tag(name = "Downtime", description = "Equipment downtime events (US-06.2)")
class DowntimeController {

    private final DowntimeService downtime;

    DowntimeController(DowntimeService downtime) {
        this.downtime = downtime;
    }

    @GetMapping
    @RequiresPermission(Permission.DOWNTIME_READ)
    @Operation(summary = "List downtime events", description = """
            Latest first by default; sortable by startedAt, endedAt and createdAt. Repeat reason to match any of \
            several. from and to find the events overlapping that period.""")
    PageResponse<DowntimeResponse> list(
            @RequestParam(required = false) UUID equipmentId,
            @Parameter(description = "true: only events still open; false: only closed ones")
            @RequestParam(required = false) Boolean open,
            @RequestParam(name = "reason", required = false) Set<DowntimeReason> reasons,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID failureReportId,
            @RequestParam(required = false) UUID workOrderId,
            @ParameterObject @PageableDefault(sort = "startedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        DowntimeFilter filter = new DowntimeFilter(equipmentId, open, reasons, from, to, failureReportId, workOrderId);
        return PageResponse.of(downtime.list(filter, pageable), DowntimeResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.DOWNTIME_READ)
    @Operation(summary = "Get one downtime event")
    DowntimeResponse get(@PathVariable UUID id) {
        return DowntimeResponse.of(downtime.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.DOWNTIME_MANAGE)
    @Operation(summary = "Record downtime", description = """
            Without endedAt the event is open and the equipment is set to Stopped. Periods of one piece of \
            equipment cannot overlap (422 DOWNTIME_OVERLAP).""")
    DowntimeResponse create(@Valid @RequestBody CreateDowntimeRequest request) {
        return DowntimeResponse.of(downtime.create(request.toInput()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.DOWNTIME_MANAGE)
    @Operation(summary = "Correct a downtime event", description = """
            Period, reason, production impact and links to the breakdown report and work order. An open event stays \
            open: close it to end it.""")
    DowntimeResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateDowntimeRequest request) {
        return DowntimeResponse.of(downtime.update(id, request.version(), request.toChange()));
    }

    @PostMapping("/{id}/close")
    @RequiresPermission(Permission.DOWNTIME_MANAGE)
    @Operation(summary = "Close a downtime event", description = "The equipment runs again and is set to Running.")
    DowntimeResponse close(@PathVariable UUID id, @Valid @RequestBody CloseDowntimeRequest request) {
        return DowntimeResponse.of(downtime.close(id, request.version(), request.toClosing()));
    }

    @PostMapping("/{id}/split")
    @RequiresPermission(Permission.DOWNTIME_MANAGE)
    @Operation(summary = "Split a downtime event in two", description = """
            The event ends at the split moment and a new one, with the given details, covers the rest: no gap, no \
            overlap. 422 SPLIT_OUTSIDE_PERIOD unless the moment lies inside the period.""")
    SplitDowntimeResponse split(@PathVariable UUID id, @Valid @RequestBody SplitDowntimeRequest request) {
        return SplitDowntimeResponse.of(downtime.split(id, request.version(), request.at(), request.secondPart()));
    }
}
