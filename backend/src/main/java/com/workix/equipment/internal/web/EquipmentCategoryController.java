package com.workix.equipment.internal.web;

import com.workix.equipment.internal.service.EquipmentCategoryService;
import com.workix.equipment.internal.web.EquipmentDtos.CategoryResponse;
import com.workix.equipment.internal.web.EquipmentDtos.CreateCategoryRequest;
import com.workix.equipment.internal.web.EquipmentDtos.UpdateCategoryRequest;
import com.workix.equipment.internal.web.EquipmentDtos.VersionRequest;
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
@RequestMapping(ApiPaths.V1 + "/equipment-categories")
@Tag(name = "Equipment categories", description = "Kinds of equipment, used to classify it (US-04.1, US-04.4)")
class EquipmentCategoryController {

    private final EquipmentCategoryService categories;

    EquipmentCategoryController(EquipmentCategoryService categories) {
        this.categories = categories;
    }

    @GetMapping
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "List equipment categories")
    PageResponse<CategoryResponse> list(@RequestParam(required = false) Boolean active,
            @ParameterObject @PageableDefault(sort = "name", size = 100) Pageable pageable) {
        return PageResponse.of(categories.list(active, pageable), CategoryResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "Get an equipment category")
    CategoryResponse get(@PathVariable UUID id) {
        return CategoryResponse.of(categories.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Add an equipment category")
    CategoryResponse create(@Valid @RequestBody CreateCategoryRequest request) {
        return CategoryResponse.of(categories.create(request.name(), request.description()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Rename an equipment category or change its description")
    CategoryResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateCategoryRequest request) {
        return CategoryResponse.of(categories.update(id, request.version(), request.name(), request.description()));
    }

    @PostMapping("/{id}/deactivate")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Deactivate an equipment category",
            description = "Equipment already in it keeps it; new equipment can no longer be put in it.")
    CategoryResponse deactivate(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return CategoryResponse.of(categories.deactivate(id, request.version()));
    }

    @PostMapping("/{id}/activate")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Reactivate a deactivated equipment category")
    CategoryResponse activate(@PathVariable UUID id, @Valid @RequestBody VersionRequest request) {
        return CategoryResponse.of(categories.activate(id, request.version()));
    }
}
