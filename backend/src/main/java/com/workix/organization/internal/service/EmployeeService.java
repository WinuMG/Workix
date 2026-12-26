package com.workix.organization.internal.service;

import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.EmployeeDepartmentChanged;
import com.workix.organization.OrganizationErrorCode;
import com.workix.organization.internal.domain.Department;
import com.workix.organization.internal.domain.DepartmentMember;
import com.workix.organization.internal.domain.DepartmentMemberRepository;
import com.workix.organization.internal.domain.DepartmentRepository;
import com.workix.organization.internal.domain.MaintenanceTeam;
import com.workix.organization.internal.domain.MaintenanceTeamRepository;
import com.workix.organization.internal.domain.Membership;
import com.workix.organization.internal.domain.TeamMember;
import com.workix.organization.internal.domain.TeamMemberRepository;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Employees and where they belong (US-03.3): the department they work in and the maintenance teams they are in. The
 * accounts themselves belong to the identity module, which knows nothing about departments; this module keeps who is
 * where, and since when.
 */
@Service
public class EmployeeService {

    private final UserDirectory users;
    private final DepartmentRepository departments;
    private final DepartmentMemberRepository departmentMembers;
    private final MaintenanceTeamRepository teams;
    private final TeamMemberRepository teamMembers;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    EmployeeService(UserDirectory users, DepartmentRepository departments,
            DepartmentMemberRepository departmentMembers, MaintenanceTeamRepository teams,
            TeamMemberRepository teamMembers, CurrentUserProvider currentUser, ApplicationEventPublisher events,
            Clock clock) {
        this.users = users;
        this.departments = departments;
        this.departmentMembers = departmentMembers;
        this.teams = teams;
        this.teamMembers = teamMembers;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /** Filters for the employee list; {@code null} means "any". */
    public record EmployeeFilter(String query, Boolean active, UUID departmentId, UUID teamId) {
    }

    /** @param department {@code null} for an employee without one */
    public record EmployeeView(UserSummary user, Department department, List<MaintenanceTeam> teams) {
    }

    public enum AssignmentKind {
        DEPARTMENT,
        TEAM
    }

    /**
     * One period of an employee in a department or team.
     *
     * @param targetId the department or team, called {@code name}
     */
    public record AssignmentView(AssignmentKind kind, UUID targetId, String name, Membership membership,
            UserSummary addedBy, UserSummary removedBy) {
    }

    /**
     * Employees by name. An organization has a few hundred users at most, and names and memberships live in two
     * modules, so they are joined and filtered in memory.
     */
    @Transactional(readOnly = true)
    public Page<EmployeeView> list(EmployeeFilter filter, Pageable pageable) {
        Map<UUID, Department> departmentOf = new HashMap<>();
        Map<UUID, Department> departmentsById = byId(departments.findAll(), Department::getId);
        departmentMembers.findByLeftAtIsNull().forEach(member ->
                departmentOf.put(member.getUserId(), departmentsById.get(member.getDepartmentId())));
        Map<UUID, MaintenanceTeam> teamsById = byId(teams.findAll(), MaintenanceTeam::getId);
        Map<UUID, List<MaintenanceTeam>> teamsOf = teamMembers.findByLeftAtIsNull().stream()
                .collect(Collectors.groupingBy(TeamMember::getUserId,
                        Collectors.mapping(member -> teamsById.get(member.getTeamId()), Collectors.toList())));

        List<EmployeeView> found = users.allUsers().stream()
                .filter(user -> matches(user, filter))
                .map(user -> new EmployeeView(user, departmentOf.get(user.id()),
                        byName(teamsOf.getOrDefault(user.id(), List.of()))))
                .filter(employee -> filter.departmentId() == null || (employee.department() != null
                        && employee.department().getId().equals(filter.departmentId())))
                .filter(employee -> filter.teamId() == null || employee.teams().stream()
                        .anyMatch(team -> team.getId().equals(filter.teamId())))
                .toList();
        List<EmployeeView> page = found.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
        return new PageImpl<>(page, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()), found.size());
    }

    @Transactional(readOnly = true)
    public EmployeeView get(UUID userId) {
        return view(load(userId));
    }

    /** Every department and team the employee is or was in: current ones first, then the latest. */
    @Transactional(readOnly = true)
    public List<AssignmentView> assignments(UUID userId) {
        load(userId);
        List<DepartmentMember> inDepartments = departmentMembers.findByUserId(userId);
        List<TeamMember> inTeams = teamMembers.findByUserId(userId);
        Map<UUID, Department> departmentsById = byId(departments.findAllById(inDepartments.stream()
                .map(DepartmentMember::getDepartmentId).collect(Collectors.toSet())), Department::getId);
        Map<UUID, MaintenanceTeam> teamsById = byId(teams.findAllById(inTeams.stream()
                .map(TeamMember::getTeamId).collect(Collectors.toSet())), MaintenanceTeam::getId);
        Map<UUID, UserSummary> people = users.findUsers(Stream.concat(inDepartments.stream(), inTeams.stream())
                .flatMap(member -> Stream.of(Optional.ofNullable(member.getAddedBy()),
                        Optional.ofNullable(member.getRemovedBy())))
                .flatMap(Optional::stream).collect(Collectors.toSet()));

        List<AssignmentView> assignments = new ArrayList<>();
        inDepartments.forEach(member -> assignments.add(assignment(AssignmentKind.DEPARTMENT,
                member.getDepartmentId(), departmentsById.get(member.getDepartmentId()).getName(), member, people)));
        inTeams.forEach(member -> assignments.add(assignment(AssignmentKind.TEAM, member.getTeamId(),
                teamsById.get(member.getTeamId()).getName(), member, people)));
        assignments.sort(Comparator
                .comparing((AssignmentView assignment) -> !assignment.membership().isCurrent())
                .thenComparing(assignment -> assignment.membership().getJoinedAt(), Comparator.reverseOrder())
                .thenComparing(AssignmentView::name));
        return assignments;
    }

    /**
     * Assigns the employee to a department; the one they were in is ended, not forgotten.
     *
     * @param departmentId {@code null} to take them out of their department
     */
    @Transactional
    public EmployeeView assignDepartment(UUID userId, UUID departmentId) {
        UserSummary user = load(userId);
        DepartmentMember previous = departmentMembers.findByUserIdAndLeftAtIsNull(userId).orElse(null);
        UUID previousId = previous == null ? null : previous.getDepartmentId();
        if (Objects.equals(previousId, departmentId)) {
            return view(user);
        }
        Department department = departmentId == null ? null : usableDepartment(user, departmentId);
        UUID actor = currentUser.require().userId();
        if (previous != null) {
            previous.end(clock.instant(), actor);
            // Written before the new row, because only one membership may be current.
            departmentMembers.saveAndFlush(previous);
        }
        if (department != null) {
            departmentMembers.saveAndFlush(new DepartmentMember(departmentId, userId, clock.instant(), actor));
        }
        events.publishEvent(new EmployeeDepartmentChanged(UUID.randomUUID(), currentUser.require().organizationId(),
                userId, previousId == null ? null : departments.findById(previousId).map(Department::getName)
                        .orElse(null),
                departmentId, department == null ? null : department.getName(), actor));
        return view(user);
    }

    private Department usableDepartment(UserSummary user, UUID departmentId) {
        Department department = departments.findById(departmentId).orElseThrow(() -> new BusinessRuleException(
                OrganizationErrorCode.DEPARTMENT_NOT_FOUND, "The department was not found."));
        if (!department.isActive()) {
            throw new BusinessRuleException(OrganizationErrorCode.DEPARTMENT_INACTIVE,
                    "Department '" + department.getName() + "' is deactivated.");
        }
        if (!user.active()) {
            throw new BusinessRuleException(OrganizationErrorCode.EMPLOYEE_INACTIVE,
                    user.fullName() + " is deactivated and cannot be assigned to a department.");
        }
        return department;
    }

    private EmployeeView view(UserSummary user) {
        Department department = departmentMembers.findByUserIdAndLeftAtIsNull(user.id())
                .flatMap(member -> departments.findById(member.getDepartmentId())).orElse(null);
        Set<UUID> teamIds = new HashSet<>();
        teamMembers.findByUserId(user.id()).stream().filter(Membership::isCurrent)
                .forEach(member -> teamIds.add(member.getTeamId()));
        return new EmployeeView(user, department, byName(teams.findAllById(teamIds)));
    }

    private UserSummary load(UUID userId) {
        UserSummary user = users.findUsers(List.of(userId)).get(userId);
        if (user == null) {
            throw NotFoundException.of("Employee", userId);
        }
        return user;
    }

    private static AssignmentView assignment(AssignmentKind kind, UUID targetId, String name, Membership membership,
            Map<UUID, UserSummary> people) {
        return new AssignmentView(kind, targetId, name, membership,
                membership.getAddedBy() == null ? null : people.get(membership.getAddedBy()),
                membership.getRemovedBy() == null ? null : people.get(membership.getRemovedBy()));
    }

    private static boolean matches(UserSummary user, EmployeeFilter filter) {
        if (filter.active() != null && filter.active() != user.active()) {
            return false;
        }
        if (filter.query() == null || filter.query().isBlank()) {
            return true;
        }
        String wanted = filter.query().trim().toLowerCase(Locale.ROOT);
        return user.fullName().toLowerCase(Locale.ROOT).contains(wanted) || user.email().contains(wanted);
    }

    private static List<MaintenanceTeam> byName(List<MaintenanceTeam> teams) {
        return teams.stream().sorted(Comparator.comparing(MaintenanceTeam::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private static <T> Map<UUID, T> byId(List<T> records, Function<T, UUID> id) {
        return records.stream().collect(Collectors.toMap(id, Function.identity()));
    }
}
