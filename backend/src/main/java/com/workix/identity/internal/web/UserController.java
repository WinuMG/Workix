package com.workix.identity.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.identity.internal.management.UserManagementService;
import com.workix.identity.internal.management.UserManagementService.UserFilter;
import com.workix.identity.internal.web.UserDtos.CreateUserRequest;
import com.workix.identity.internal.web.UserDtos.UpdateUserRequest;
import com.workix.identity.internal.web.UserDtos.UserResponse;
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

import java.time.Clock;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/users")
@RequiresPermission(Permission.USER_MANAGE)
@Tag(name = "Users", description = "Employee accounts and their roles (US-03.1)")
class UserController {

    private final UserManagementService users;
    private final Clock clock;

    UserController(UserManagementService users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    @GetMapping
    @Operation(summary = "List users", description = "Sortable by fullName, email, createdAt and lastLoginAt.")
    PageResponse<UserResponse> list(
            @Parameter(description = "Part of the name or email") @RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) UUID roleId,
            @ParameterObject @PageableDefault(sort = "fullName") Pageable pageable) {
        return PageResponse.of(users.list(new UserFilter(q, active, roleId), pageable), this::toResponse);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a user")
    UserResponse get(@PathVariable UUID id) {
        return toResponse(users.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a user", description = "The email must not be used by any other user (409).")
    UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return toResponse(users.create(request.email(), request.fullName(), request.password(), request.roleIds()));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Edit a user and choose their roles",
            description = "New roles take effect at the user's next token refresh.")
    UserResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
        return toResponse(users.update(id, request.version(), request.email(), request.fullName(),
                request.roleIds()));
    }

    @PostMapping("/{id}/deactivate")
    @Operation(summary = "Deactivate a user",
            description = "Ends every session of the user and blocks their login. Users are never deleted.")
    UserResponse deactivate(@PathVariable UUID id) {
        return toResponse(users.deactivate(id));
    }

    @PostMapping("/{id}/activate")
    @Operation(summary = "Activate a deactivated user")
    UserResponse activate(@PathVariable UUID id) {
        return toResponse(users.activate(id));
    }

    private UserResponse toResponse(UserAccount user) {
        return UserResponse.of(user, clock.instant());
    }
}
