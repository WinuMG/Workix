package com.workix.identity.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.identity.internal.domain.Role;
import com.workix.identity.internal.management.PermissionCatalog;
import com.workix.identity.internal.management.RoleManagementService;
import com.workix.identity.internal.web.RoleDtos.CreateRoleRequest;
import com.workix.identity.internal.web.RoleDtos.PermissionResponse;
import com.workix.identity.internal.web.RoleDtos.RoleResponse;
import com.workix.identity.internal.web.RoleDtos.UpdateRoleRequest;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@RestController
@Tag(name = "Roles", description = "Roles of the organization and the permissions they grant (US-03.4)")
class RoleController {

    /** Role managers edit roles; user managers need to read them to assign them. */
    private static final String READ_ROLES = "hasAnyAuthority('ROLE_MANAGE', 'USER_MANAGE')";

    private final RoleManagementService roles;
    private final PermissionCatalog permissions;

    RoleController(RoleManagementService roles, PermissionCatalog permissions) {
        this.roles = roles;
        this.permissions = permissions;
    }

    @GetMapping(ApiPaths.V1 + "/roles")
    @PreAuthorize(READ_ROLES)
    @Operation(summary = "List roles")
    PageResponse<RoleResponse> list(@ParameterObject @PageableDefault(sort = "name") Pageable pageable) {
        Page<Role> page = roles.list(pageable);
        Map<UUID, Long> counts = roles.userCounts(page.map(Role::getId).getContent());
        return PageResponse.of(page, role -> RoleResponse.of(role, counts.getOrDefault(role.getId(), 0L)));
    }

    @GetMapping(ApiPaths.V1 + "/roles/{id}")
    @PreAuthorize(READ_ROLES)
    @Operation(summary = "Get a role")
    RoleResponse get(@PathVariable UUID id) {
        return toResponse(roles.get(id));
    }

    @PostMapping(ApiPaths.V1 + "/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.ROLE_MANAGE)
    @Operation(summary = "Create a role", description = "The role's code is derived from its name.")
    RoleResponse create(@Valid @RequestBody CreateRoleRequest request) {
        return toResponse(roles.create(request.name(), Objects.requireNonNullElse(request.description(), ""),
                request.permissions()));
    }

    @PutMapping(ApiPaths.V1 + "/roles/{id}")
    @RequiresPermission(Permission.ROLE_MANAGE)
    @Operation(summary = "Edit a role and choose its permissions",
            description = "Users holding the role get the new permissions at their next token refresh.")
    RoleResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateRoleRequest request) {
        return toResponse(roles.update(id, request.version(), request.name(),
                Objects.requireNonNullElse(request.description(), ""), request.permissions()));
    }

    @DeleteMapping(ApiPaths.V1 + "/roles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(Permission.ROLE_MANAGE)
    @Operation(summary = "Delete a role",
            description = "Only roles you created and that no user holds can be deleted.")
    void delete(@PathVariable UUID id) {
        roles.delete(id);
    }

    @GetMapping(ApiPaths.V1 + "/permissions")
    @RequiresPermission(Permission.ROLE_MANAGE)
    @Operation(summary = "List every permission", description = "The same for every organization.")
    List<PermissionResponse> permissions() {
        return permissions.list().stream()
                .map(entry -> new PermissionResponse(entry.code(), entry.description()))
                .toList();
    }

    private RoleResponse toResponse(Role role) {
        return RoleResponse.of(role, roles.userCounts(List.of(role.getId())).getOrDefault(role.getId(), 0L));
    }
}
