package com.workix.organization.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.organization.internal.service.TeamService;
import com.workix.organization.internal.service.TeamService.TeamFilter;
import com.workix.organization.internal.web.TeamDtos.AddMemberRequest;
import com.workix.organization.internal.web.TeamDtos.CreateTeamRequest;
import com.workix.organization.internal.web.TeamDtos.TeamMemberResponse;
import com.workix.organization.internal.web.TeamDtos.TeamResponse;
import com.workix.organization.internal.web.TeamDtos.UpdateTeamRequest;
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
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping(ApiPaths.V1 + "/teams")
@Tag(name = "Teams", description = "Maintenance teams and their members (US-03.3)")
class TeamController {

    private final TeamService teams;

    TeamController(TeamService teams) {
        this.teams = teams;
    }

    @GetMapping
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "List maintenance teams", description = "Sortable by name and createdAt.")
    PageResponse<TeamResponse> list(
            @Parameter(description = "Part of the name or description") @RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean active,
            @ParameterObject @PageableDefault(sort = "name") Pageable pageable) {
        return PageResponse.of(teams.list(new TeamFilter(q, active), pageable), TeamResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "Get a maintenance team")
    TeamResponse get(@PathVariable UUID id) {
        return TeamResponse.of(teams.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Create a maintenance team", description = "The name must be free (409 TEAM_NAME_TAKEN).")
    TeamResponse create(@Valid @RequestBody CreateTeamRequest request) {
        return TeamResponse.of(teams.create(request.name(), request.description()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Edit a maintenance team")
    TeamResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateTeamRequest request) {
        return TeamResponse.of(teams.update(id, request.version(), request.name(), request.description()));
    }

    @PostMapping("/{id}/deactivate")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Deactivate a maintenance team",
            description = "Teams are never deleted. The members stay in it.")
    TeamResponse deactivate(@PathVariable UUID id) {
        return TeamResponse.of(teams.deactivate(id));
    }

    @PostMapping("/{id}/activate")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Activate a maintenance team")
    TeamResponse activate(@PathVariable UUID id) {
        return TeamResponse.of(teams.activate(id));
    }

    @GetMapping("/{id}/members")
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "List the members of a team", description = """
            Always newest first; sort is ignored. current=true is who is in the team now, current=false who left, \
            and without it the whole history.""")
    PageResponse<TeamMemberResponse> members(@PathVariable UUID id,
            @RequestParam(required = false) Boolean current, @ParameterObject Pageable pageable) {
        return PageResponse.of(teams.members(id, current, pageable), TeamMemberResponse::of);
    }

    @PostMapping("/{id}/members")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Add an employee to a team", description = """
            An employee can be in several teams. Refused when they are already in it (409 ALREADY_TEAM_MEMBER), are \
            deactivated (422 EMPLOYEE_INACTIVE) or the team is (422 TEAM_INACTIVE).""")
    TeamMemberResponse addMember(@PathVariable UUID id, @Valid @RequestBody AddMemberRequest request) {
        return TeamMemberResponse.of(teams.addMember(id, request.userId()));
    }

    @DeleteMapping("/{id}/members/{userId}")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Remove an employee from a team",
            description = "Ends the membership, which stays in the history. Returns the ended membership.")
    TeamMemberResponse removeMember(@PathVariable UUID id, @PathVariable UUID userId) {
        return TeamMemberResponse.of(teams.removeMember(id, userId));
    }
}
