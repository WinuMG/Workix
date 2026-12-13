package com.workix.equipment.internal.web;

import com.workix.equipment.internal.service.EquipmentComponentService;
import com.workix.equipment.internal.web.EquipmentDtos.ComponentResponse;
import com.workix.equipment.internal.web.EquipmentDtos.CreateComponentRequest;
import com.workix.equipment.internal.web.EquipmentDtos.UpdateComponentRequest;
import com.workix.equipment.internal.web.EquipmentDtos.VersionRequest;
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

/**
 * Components of equipment (US-04.4). A flat resource filtered by {@code equipmentId}, so a component keeps one
 * address that breakdown reports and other modules can use.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/equipment-components")
@Tag(name = "Equipment components", description = "Parts of equipment that can fail on their own (US-04.4)")
class EquipmentComponentController {

    private final EquipmentComponentService components;

    EquipmentComponentController(EquipmentComponentService components) {
        this.components = components;
    }

    @GetMapping
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "List equipment components")
    PageResponse<ComponentResponse> list(
            @Parameter(description = "Only the components of this equipment") @RequestParam(required = false)
            UUID equipmentId,
            @Parameter(description = "Only active (true) or deactivated (false) components")
            @RequestParam(required = false) Boolean active,
            @ParameterObject @PageableDefault(sort = "name", size = 100) Pageable pageable) {
        return PageResponse.of(components.list(equipmentId, active, pageable), ComponentResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "Get an equipment component")
    ComponentResponse get(@PathVariable UUID id) {
        return ComponentResponse.of(components.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Add a component to equipment")
    ComponentResponse create(@Valid @RequestBody CreateComponentRequest request) {
        return ComponentResponse.of(components.create(request.equipmentId(), request.toDetails()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Edit an equipment component")
    ComponentResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateComponentRequest request) {
        return ComponentResponse.of(components.update(id, request.version(), request.toDetails()));
    }

    @PostMapping("/{id}/deactivate")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Deactivate an equipment component",
            description = "It stays visible in history, but new breakdown reports can no longer name it.")
    ComponentResponse deactivate(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return ComponentResponse.of(components.deactivate(id, request.version()));
    }

    @PostMapping("/{id}/activate")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Reactivate a deactivated equipment component")
    ComponentResponse activate(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return ComponentResponse.of(components.activate(id, request.version()));
    }
}
