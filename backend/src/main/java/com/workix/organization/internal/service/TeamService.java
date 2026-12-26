package com.workix.organization.internal.service;

import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.MaintenanceTeamChanged;
import com.workix.organization.MaintenanceTeamChanged.Change;
import com.workix.organization.OrganizationErrorCode;
import com.workix.organization.TeamMembershipChanged;
import com.workix.organization.internal.domain.MaintenanceTeam;
import com.workix.organization.internal.domain.MaintenanceTeamRepository;
import com.workix.organization.internal.domain.TeamMember;
import com.workix.organization.internal.domain.TeamMemberRepository;
import com.workix.organization.internal.domain.TeamSize;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Maintenance teams and who is in them (US-03.3, sub-task 03.3.1). Team names are unique in the organization. A team
 * is deactivated instead of deleted, and removing someone ends their membership instead of deleting it.
 */
@Service
public class TeamService {

    private final MaintenanceTeamRepository teams;
    private final TeamMemberRepository members;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    TeamService(MaintenanceTeamRepository teams, TeamMemberRepository members, UserDirectory users,
            CurrentUserProvider currentUser, ApplicationEventPublisher events, Clock clock) {
        this.teams = teams;
        this.members = members;
        this.users = users;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /** Filters for the team list; {@code null} means "any". */
    public record TeamFilter(String query, Boolean active) {
    }

    /** @param memberCount how many people are in the team now */
    public record TeamView(MaintenanceTeam team, long memberCount) {
    }

    /** One membership with the people it names. {@code addedBy} and {@code removedBy} can be {@code null}. */
    public record MemberView(TeamMember membership, UserSummary user, UserSummary addedBy, UserSummary removedBy) {
    }

    @Transactional(readOnly = true)
    public Page<TeamView> list(TeamFilter filter, Pageable pageable) {
        Page<MaintenanceTeam> page = teams.findAll(matching(filter), pageable);
        List<UUID> ids = page.map(MaintenanceTeam::getId).getContent();
        Map<UUID, Long> sizes = ids.isEmpty() ? Map.of() : members.countCurrent(ids).stream()
                .collect(Collectors.toMap(TeamSize::teamId, TeamSize::members));
        return page.map(team -> new TeamView(team, sizes.getOrDefault(team.getId(), 0L)));
    }

    @Transactional(readOnly = true)
    public TeamView get(UUID id) {
        return view(load(id));
    }

    @Transactional
    public TeamView create(String name, String description) {
        requireFree(name, null);
        MaintenanceTeam team = teams.saveAndFlush(new MaintenanceTeam(name, description));
        publish(team, Change.CREATED, null);
        return view(team);
    }

    @Transactional
    public TeamView update(UUID id, long version, String name, String description) {
        MaintenanceTeam team = load(id);
        team.checkVersion(version);
        requireFree(name, id);
        String previousName = team.getName();
        String previousDescription = team.getDescription();
        team.change(name, description);
        teams.saveAndFlush(team);
        if (!previousName.equals(team.getName()) || !Objects.equals(previousDescription, team.getDescription())) {
            publish(team, Change.UPDATED, previousName);
        }
        return view(team);
    }

    /** Its members stay in it, so activating the team again brings it back as it was. */
    @Transactional
    public TeamView deactivate(UUID id) {
        MaintenanceTeam team = load(id);
        if (team.isActive()) {
            team.deactivate();
            teams.saveAndFlush(team);
            publish(team, Change.DEACTIVATED, team.getName());
        }
        return view(team);
    }

    @Transactional
    public TeamView activate(UUID id) {
        MaintenanceTeam team = load(id);
        if (!team.isActive()) {
            team.activate();
            teams.saveAndFlush(team);
            publish(team, Change.ACTIVATED, team.getName());
        }
        return view(team);
    }

    /**
     * The memberships of a team, newest first.
     *
     * @param current {@code true} for who is in the team now, {@code false} for who left, {@code null} for the whole
     *                history
     */
    @Transactional(readOnly = true)
    public Page<MemberView> members(UUID teamId, Boolean current, Pageable pageable) {
        load(teamId);
        // The query has its own order; a sort from the request would be added behind it and could name any field.
        Page<TeamMember> page = members.findOfTeam(teamId, current,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        Map<UUID, UserSummary> people = users.findUsers(page.stream()
                .flatMap(member -> Stream.of(member.getUserId(), member.getAddedBy(), member.getRemovedBy()))
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return page.map(member -> view(member, people));
    }

    @Transactional
    public MemberView addMember(UUID teamId, UUID userId) {
        MaintenanceTeam team = lock(teamId);
        if (!team.isActive()) {
            throw new BusinessRuleException(OrganizationErrorCode.TEAM_INACTIVE,
                    "Team '" + team.getName() + "' is deactivated. Activate it before adding members.");
        }
        UserSummary user = users.findUsers(List.of(userId)).get(userId);
        if (user == null) {
            throw new BusinessRuleException(OrganizationErrorCode.EMPLOYEE_NOT_FOUND, "The employee was not found.");
        }
        if (!user.active()) {
            throw new BusinessRuleException(OrganizationErrorCode.EMPLOYEE_INACTIVE,
                    user.fullName() + " is deactivated and cannot join a team.");
        }
        if (members.findByTeamIdAndUserIdAndLeftAtIsNull(teamId, userId).isPresent()) {
            throw new ConflictException(OrganizationErrorCode.ALREADY_TEAM_MEMBER,
                    user.fullName() + " is already in team '" + team.getName() + "'.");
        }
        UUID actor = currentUser.require().userId();
        TeamMember member = members.saveAndFlush(new TeamMember(teamId, userId, clock.instant(), actor));
        publish(team, userId, true, actor);
        return view(member, users.findUsers(List.of(userId, actor)));
    }

    /** Ends the membership. It stays in the history of the team and of the employee. */
    @Transactional
    public MemberView removeMember(UUID teamId, UUID userId) {
        MaintenanceTeam team = lock(teamId);
        TeamMember member = members.findByTeamIdAndUserIdAndLeftAtIsNull(teamId, userId)
                .orElseThrow(() -> NotFoundException.of("Team member", userId));
        UUID actor = currentUser.require().userId();
        member.end(clock.instant(), actor);
        members.saveAndFlush(member);
        publish(team, userId, false, actor);
        return view(member, users.findUsers(Stream.of(userId, member.getAddedBy(), actor)
                .filter(Objects::nonNull).collect(Collectors.toSet())));
    }

    private TeamView view(MaintenanceTeam team) {
        return new TeamView(team, members.countCurrent(List.of(team.getId())).stream()
                .mapToLong(TeamSize::members).sum());
    }

    private static MemberView view(TeamMember member, Map<UUID, UserSummary> people) {
        return new MemberView(member, people.get(member.getUserId()),
                member.getAddedBy() == null ? null : people.get(member.getAddedBy()),
                member.getRemovedBy() == null ? null : people.get(member.getRemovedBy()));
    }

    private MaintenanceTeam load(UUID id) {
        return teams.findById(id).orElseThrow(() -> NotFoundException.of("Team", id));
    }

    private MaintenanceTeam lock(UUID id) {
        return teams.findLockedById(id).orElseThrow(() -> NotFoundException.of("Team", id));
    }

    private void requireFree(String name, UUID exceptId) {
        String trimmed = name.trim();
        boolean taken = exceptId == null ? teams.existsByNameIgnoreCase(trimmed)
                : teams.existsByNameIgnoreCaseAndIdNot(trimmed, exceptId);
        if (taken) {
            throw new ConflictException(OrganizationErrorCode.TEAM_NAME_TAKEN,
                    "A team named '" + trimmed + "' already exists.");
        }
    }

    private void publish(MaintenanceTeam team, Change change, String previousName) {
        events.publishEvent(new MaintenanceTeamChanged(UUID.randomUUID(), team.getOrganizationId(), team.getId(),
                change, previousName, team.getName(), currentUser.require().userId()));
    }

    private void publish(MaintenanceTeam team, UUID userId, boolean joined, UUID actor) {
        events.publishEvent(new TeamMembershipChanged(UUID.randomUUID(), team.getOrganizationId(), team.getId(),
                team.getName(), userId, joined, actor));
    }

    private static Specification<MaintenanceTeam> matching(TeamFilter filter) {
        Specification<MaintenanceTeam> spec = Specification.unrestricted();
        if (filter.query() != null && !filter.query().isBlank()) {
            String pattern = "%" + Like.escape(filter.query().trim().toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("description")), pattern, Like.ESCAPE)));
        }
        if (filter.active() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("active"), filter.active()));
        }
        return spec;
    }
}
