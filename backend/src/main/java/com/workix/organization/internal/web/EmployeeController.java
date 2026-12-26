package com.workix.organization.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.organization.internal.service.EmployeeService;
import com.workix.organization.internal.service.EmployeeService.EmployeeFilter;
import com.workix.organization.internal.web.TeamDtos.AssignDepartmentRequest;
import com.workix.organization.internal.web.TeamDtos.AssignmentResponse;
import com.workix.organization.internal.web.TeamDtos.EmployeeResponse;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/employees")
@RequiresPermission(Permission.ORGANIZATION_MANAGE)
@Tag(name = "Employees", description = "Which department and maintenance teams employees belong to (US-03.3)")
class EmployeeController {

    private final EmployeeService employees;

    EmployeeController(EmployeeService employees) {
        this.employees = employees;
    }

    @GetMapping
    @Operation(summary = "List employees with their department and teams",
            description = "Always by name; sort is ignored. Accounts and roles are managed under /users.")
    PageResponse<EmployeeResponse> list(
            @Parameter(description = "Part of the name or email") @RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) UUID teamId,
            @ParameterObject Pageable pageable) {
        return PageResponse.of(employees.list(new EmployeeFilter(q, active, departmentId, teamId), pageable),
                EmployeeResponse::of);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an employee with their department and teams")
    EmployeeResponse get(@PathVariable UUID id) {
        return EmployeeResponse.of(employees.get(id));
    }

    @GetMapping("/{id}/assignments")
    @Operation(summary = "List every department and team an employee is or was in",
            description = "Current ones first, then the latest.")
    List<AssignmentResponse> assignments(@PathVariable UUID id) {
        return employees.assignments(id).stream().map(AssignmentResponse::of).toList();
    }

    @PutMapping("/{id}/department")
    @Operation(summary = "Assign an employee to a department", description = """
            Moves them out of the department they were in, which stays in their history. Without departmentId they \
            have no department.""")
    EmployeeResponse assignDepartment(@PathVariable UUID id, @Valid @RequestBody AssignDepartmentRequest request) {
        return EmployeeResponse.of(employees.assignDepartment(id, request.departmentId()));
    }
}
