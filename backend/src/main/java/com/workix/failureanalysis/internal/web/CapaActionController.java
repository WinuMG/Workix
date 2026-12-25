package com.workix.failureanalysis.internal.web;

import com.workix.failureanalysis.internal.service.CapaService;
import com.workix.failureanalysis.internal.service.CapaService.ActionFilter;
import com.workix.failureanalysis.internal.web.InvestigationDtos.ActionRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.ActionResponse;
import com.workix.failureanalysis.internal.web.InvestigationDtos.DoneRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.UpdateActionRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.VerifyRequest;
import com.workix.failureanalysis.internal.web.InvestigationDtos.VersionRequest;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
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

import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/capa-actions")
@Tag(name = "Corrective and preventive actions", description = "CAPA of failure investigations (US-10.4)")
class CapaActionController {

    private final CapaService actions;

    CapaActionController(CapaService actions) {
        this.actions = actions;
    }

    @GetMapping
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "List actions", description = """
            Soonest due first by default. mine=true: your own; overdue=true: past their due date and not done.""")
    PageResponse<ActionResponse> list(
            @RequestParam(required = false) UUID investigationId,
            @RequestParam(required = false) Boolean mine,
            @RequestParam(required = false) Boolean overdue,
            @ParameterObject @PageableDefault(sort = "dueDate") Pageable pageable) {
        return PageResponse.of(actions.list(new ActionFilter(investigationId, mine, overdue), pageable),
                ActionResponse::of);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Plan a corrective or preventive action", description = """
            For an investigation that is still to be done; the investigator or a maintenance manager. The owner must \
            be an active user who can see failure analysis; empty owns it yourself.""")
    ActionResponse add(@Valid @RequestBody ActionRequest request) {
        return ActionResponse.of(actions.add(request.investigationId(), request.toInput()));
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Get one action")
    ActionResponse get(@PathVariable UUID id) {
        return ActionResponse.of(actions.get(id));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Change what is to be done, by whom and by when", description = """
            The investigator or a maintenance manager; a verified action is final.""")
    ActionResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateActionRequest request) {
        return ActionResponse.of(actions.update(id, request.version(), request.toInput()));
    }

    @PostMapping("/{id}/start")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Start working on the action", description = "The owner or a maintenance manager.")
    ActionResponse start(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return ActionResponse.of(actions.start(id, request.version()));
    }

    @PostMapping("/{id}/done")
    @RequiresPermission(Permission.FAILURE_READ)
    @Operation(summary = "Mark the action as done", description = "The owner or a maintenance manager.")
    ActionResponse done(@PathVariable UUID id, @Valid @RequestBody DoneRequest request) {
        return ActionResponse.of(actions.done(id, request.version(), request.note()));
    }

    @PostMapping("/{id}/verify")
    @RequiresPermission(Permission.FAILURE_INVESTIGATE)
    @Operation(summary = "Verify whether a done action worked", description = """
            effective=true: VERIFIED. effective=false: the action is open again and a completed investigation is \
            reopened, so its failure reports wait for the new fix.""")
    ActionResponse verify(@PathVariable UUID id, @Valid @RequestBody VerifyRequest request) {
        return ActionResponse.of(actions.verify(id, request.version(), request.effective(), request.note()));
    }
}
