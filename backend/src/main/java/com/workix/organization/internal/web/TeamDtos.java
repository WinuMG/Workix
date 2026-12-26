package com.workix.organization.internal.web;

import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.internal.domain.TeamMember;
import com.workix.organization.internal.service.EmployeeService.AssignmentKind;
import com.workix.organization.internal.service.EmployeeService.AssignmentView;
import com.workix.organization.internal.service.EmployeeService.EmployeeView;
import com.workix.organization.internal.service.TeamService.MemberView;
import com.workix.organization.internal.service.TeamService.TeamView;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the team and employee endpoints (US-03.3). */
final class TeamDtos {

    private TeamDtos() {
    }

    record CreateTeamRequest(@NotBlank @Size(max = 100) String name, @Size(max = 500) String description) {
    }

    record UpdateTeamRequest(@NotBlank @Size(max = 100) String name, @Size(max = 500) String description,
            @NotNull Long version) {
    }

    record AddMemberRequest(@NotNull UUID userId) {
    }

    /** @param departmentId empty takes the employee out of their department */
    record AssignDepartmentRequest(UUID departmentId) {
    }

    /** @param memberCount how many people are in the team now */
    record TeamResponse(UUID id, String name, String description, boolean active, long memberCount,
            Instant createdAt, Instant updatedAt, long version) {

        static TeamResponse of(TeamView view) {
            return new TeamResponse(view.team().getId(), view.team().getName(), view.team().getDescription(),
                    view.team().isActive(), view.memberCount(), view.team().getCreatedAt(),
                    view.team().getUpdatedAt(), view.team().getVersion());
        }
    }

    /** @param active a deactivated employee cannot log in, but stays in the team until removed */
    record PersonReference(UUID id, String fullName, boolean active) {

        static PersonReference of(UserSummary user) {
            return user == null ? null : new PersonReference(user.id(), user.fullName(), user.active());
        }
    }

    /**
     * One period of an employee in the team.
     *
     * @param leftAt empty while they are in it
     */
    record TeamMemberResponse(UUID id, PersonReference employee, Instant joinedAt, PersonReference addedBy,
            Instant leftAt, PersonReference removedBy) {

        static TeamMemberResponse of(MemberView view) {
            TeamMember membership = view.membership();
            return new TeamMemberResponse(membership.getId(), PersonReference.of(view.user()),
                    membership.getJoinedAt(), PersonReference.of(view.addedBy()), membership.getLeftAt(),
                    PersonReference.of(view.removedBy()));
        }
    }

    record NamedReference(UUID id, String name) {
    }

    /** @param department empty for an employee without one */
    record EmployeeResponse(UUID id, String fullName, String email, boolean active, NamedReference department,
            List<NamedReference> teams) {

        static EmployeeResponse of(EmployeeView view) {
            return new EmployeeResponse(view.user().id(), view.user().fullName(), view.user().email(),
                    view.user().active(),
                    view.department() == null ? null
                            : new NamedReference(view.department().getId(), view.department().getName()),
                    view.teams().stream().map(team -> new NamedReference(team.getId(), team.getName())).toList());
        }
    }

    /**
     * One period of an employee in a department or team.
     *
     * @param target the department or team
     * @param leftAt empty while they are in it
     */
    record AssignmentResponse(UUID id, AssignmentKind kind, NamedReference target, Instant joinedAt,
            PersonReference addedBy, Instant leftAt, PersonReference removedBy) {

        static AssignmentResponse of(AssignmentView view) {
            return new AssignmentResponse(view.membership().getId(), view.kind(),
                    new NamedReference(view.targetId(), view.name()), view.membership().getJoinedAt(),
                    PersonReference.of(view.addedBy()), view.membership().getLeftAt(),
                    PersonReference.of(view.removedBy()));
        }
    }
}
