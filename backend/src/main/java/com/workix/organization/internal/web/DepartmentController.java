package com.workix.organization.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.organization.internal.service.DepartmentService;
import com.workix.organization.internal.service.DepartmentService.DepartmentFilter;
import com.workix.organization.internal.web.OrganizationDtos.CreateDepartmentRequest;
import com.workix.organization.internal.web.OrganizationDtos.DepartmentResponse;
import com.workix.organization.internal.web.OrganizationDtos.UpdateDepartmentRequest;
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

@RestController
@RequestMapping(ApiPaths.V1 + "/departments")
@Tag(name = "Departments", description = "Departments of the organization (US-03.2)")
class DepartmentController {

    private final DepartmentService departments;

    DepartmentController(DepartmentService departments) {
        this.departments = departments;
    }

    @GetMapping
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "List departments", description = "Sortable by name, code and createdAt.")
    PageResponse<DepartmentResponse> list(
            @Parameter(description = "Part of the name or code") @RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean active,
            @ParameterObject @PageableDefault(sort = "name") Pageable pageable) {
        return PageResponse.of(departments.list(new DepartmentFilter(q, active), pageable), DepartmentResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "Get a department")
    DepartmentResponse get(@PathVariable UUID id) {
        return DepartmentResponse.of(departments.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Create a department")
    DepartmentResponse create(@Valid @RequestBody CreateDepartmentRequest request) {
        return DepartmentResponse.of(departments.create(request.name(), request.code(), request.description(),
                request.downtimeCostPerHour()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Edit a department")
    DepartmentResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateDepartmentRequest request) {
        return DepartmentResponse.of(departments.update(id, request.version(), request.name(), request.code(),
                request.description(), request.downtimeCostPerHour()));
    }

    @PostMapping("/{id}/deactivate")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Deactivate a department", description = "Departments are never deleted.")
    DepartmentResponse deactivate(@PathVariable UUID id) {
        return DepartmentResponse.of(departments.deactivate(id));
    }

    @PostMapping("/{id}/activate")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Activate a department")
    DepartmentResponse activate(@PathVariable UUID id) {
        return DepartmentResponse.of(departments.activate(id));
    }
}
