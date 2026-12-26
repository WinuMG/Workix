package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.CapaActionAssigned;
import com.workix.failureanalysis.CapaActionStatus;
import com.workix.failureanalysis.CapaActionType;
import com.workix.failureanalysis.CapaActionVerified;
import com.workix.failureanalysis.internal.domain.CapaAction;
import com.workix.failureanalysis.internal.domain.CapaAction.Plan;
import com.workix.failureanalysis.internal.domain.CapaActionRepository;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.InvestigationRepository;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.error.NotFoundException;
import jakarta.persistence.criteria.Subquery;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Corrective and preventive actions (CAPA, US-10.4): the investigator or a maintenance manager plans them with an
 * owner and a due date; the owner works them; a maintenance manager verifies that they worked. An action that did not
 * work is open again and reopens its investigation, so its failure reports cannot close until it is fixed.
 */
@Service
public class CapaService {

    private final CapaActionRepository actions;
    private final InvestigationRepository investigations;
    private final InvestigationAccess access;
    private final InvestigationService investigationService;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    CapaService(CapaActionRepository actions, InvestigationRepository investigations, InvestigationAccess access,
            InvestigationService investigationService, UserDirectory users, CurrentUserProvider currentUser,
            ApplicationEventPublisher events, Clock clock) {
        this.actions = actions;
        this.investigations = investigations;
        this.access = access;
        this.investigationService = investigationService;
        this.users = users;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Filters for the list; {@code null} means "any".
     *
     * @param mine    {@code true}: only the caller's own actions
     * @param overdue {@code true}: only those past their due date and not done
     */
    public record ActionFilter(UUID investigationId, Boolean mine, Boolean overdue) {
    }

    /** An action with the people it names and its investigation's number. */
    public record ActionView(CapaAction action, long investigationNumber, Map<UUID, UserSummary> people,
            LocalDate today) {
    }

    /**
     * What a new or changed action is about.
     *
     * @param ownerId empty: the caller
     */
    public record ActionInput(CapaActionType type, String description, UUID ownerId, LocalDate dueDate) {
    }

    @Transactional(readOnly = true)
    public Page<ActionView> list(ActionFilter filter, Pageable pageable) {
        CurrentUser user = currentUser.require();
        LocalDate today = access.today();
        Page<CapaAction> page = actions.findAll(visibleTo(user).and(matching(filter, user, today)), pageable);
        Set<UUID> people = new LinkedHashSet<>();
        page.forEach(action -> people.add(action.getOwnerId()));
        Map<UUID, UserSummary> names = users.findUsers(people);
        Map<UUID, Long> numbers = investigations.findAllById(
                page.map(CapaAction::getInvestigationId).toSet()).stream()
                .collect(Collectors.toMap(Investigation::getId, Investigation::getNumber));
        return page.map(action -> new ActionView(action, numbers.getOrDefault(action.getInvestigationId(), 0L),
                names, today));
    }

    @Transactional(readOnly = true)
    public ActionView get(UUID id) {
        CurrentUser user = currentUser.require();
        CapaAction action = loadVisible(id, user);
        return view(action, investigations.findById(action.getInvestigationId()).orElseThrow());
    }

    /** Plans an action for an investigation that is still to be done (US-10.4). */
    @Transactional
    public ActionView add(UUID investigationId, ActionInput input) {
        CurrentUser user = currentUser.require();
        Investigation investigation = access.loadLocked(investigationId, user);
        InvestigationAccess.requireInvestigatorOrManager(investigation, user, "plan actions for");
        if (!investigation.getStatus().isActive()) {
            throw new InvalidStateTransitionException("investigation", investigation.getStatus(), "add actions to");
        }
        Plan plan = plan(input, user);
        CapaAction action = actions.saveAndFlush(new CapaAction(investigationId, plan, user.userId()));
        announceOwner(action, user);
        return view(action, investigation);
    }

    /** Changes what is to be done, by whom and by when; a new owner is told. */
    @Transactional
    public ActionView update(UUID id, long version, ActionInput input) {
        CurrentUser user = currentUser.require();
        CapaAction action = loadForChange(id, version, user);
        Investigation investigation = investigations.findById(action.getInvestigationId()).orElseThrow();
        InvestigationAccess.requireInvestigatorOrManager(investigation, user, "change actions of");
        UUID previousOwner = action.getOwnerId();
        action.replan(plan(input, user));
        actions.flush();
        if (!previousOwner.equals(action.getOwnerId())) {
            announceOwner(action, user);
        }
        return view(action, investigation);
    }

    /** The owner starts working on it. */
    @Transactional
    public ActionView start(UUID id, long version) {
        CurrentUser user = currentUser.require();
        CapaAction action = loadForChange(id, version, user);
        requireOwnerOrManager(action, user, "start");
        action.start(clock.instant());
        actions.flush();
        return view(action, investigations.findById(action.getInvestigationId()).orElseThrow());
    }

    /** The owner finished it; a maintenance manager verifies it later. */
    @Transactional
    public ActionView done(UUID id, long version, String note) {
        CurrentUser user = currentUser.require();
        CapaAction action = loadForChange(id, version, user);
        requireOwnerOrManager(action, user, "finish");
        action.done(note, user.userId(), clock.instant());
        actions.flush();
        return view(action, investigations.findById(action.getInvestigationId()).orElseThrow());
    }

    /**
     * A maintenance manager checks whether a done action worked (US-10.4). When it did not, the action is open again
     * and a completed investigation is reopened, so its failure reports wait for the new fix.
     */
    @Transactional
    public ActionView verify(UUID id, long version, boolean effective, String note) {
        CurrentUser user = currentUser.require();
        CapaAction found = loadVisible(id, user);
        // The investigation first, then the action: the same order as completing the investigation.
        Investigation investigation = access.loadLocked(found.getInvestigationId(), user);
        CapaAction action = loadForChange(id, version, user);
        action.verify(effective, note, user.userId(), clock.instant());
        actions.flush();
        if (!effective) {
            investigationService.reopenBecause(investigation,
                    "Action did not work: " + action.getDescription(), action, user.userId());
        }
        events.publishEvent(new CapaActionVerified(UUID.randomUUID(), action.getOrganizationId(), action.getId(),
                action.getInvestigationId(), effective, user.userId()));
        return view(action, investigation);
    }

    private Plan plan(ActionInput input, CurrentUser user) {
        UUID owner = input.ownerId() != null ? input.ownerId() : user.userId();
        access.requireParticipant(owner);
        access.requireNotPast(input.dueDate());
        return new Plan(input.type(), input.description(), owner, input.dueDate());
    }

    private void announceOwner(CapaAction action, CurrentUser user) {
        events.publishEvent(new CapaActionAssigned(UUID.randomUUID(), action.getOrganizationId(), action.getId(),
                action.getInvestigationId(), action.getType(), action.getOwnerId(), action.getDueDate(),
                user.userId()));
    }

    private static void requireOwnerOrManager(CapaAction action, CurrentUser user, String verb) {
        if (!action.getOwnerId().equals(user.userId()) && !InvestigationAccess.isManager(user)) {
            throw new AccessDeniedException("Only the owner of the action or a maintenance manager may " + verb
                    + " it.");
        }
    }

    /** An action the user may see: one of an investigation they may see, or their own. */
    private CapaAction loadVisible(UUID id, CurrentUser user) {
        Specification<CapaAction> byId = (root, q, cb) -> cb.equal(root.get("id"), id);
        return actions.findOne(byId.and(visibleTo(user))).orElseThrow(() -> NotFoundException.of("Action", id));
    }

    private CapaAction loadForChange(UUID id, long version, CurrentUser user) {
        CapaAction action = loadVisible(id, user);
        action.checkVersion(version);
        return action;
    }

    private ActionView view(CapaAction action, Investigation investigation) {
        Set<UUID> people = new LinkedHashSet<>(List.of(action.getOwnerId(), action.getCreatedBy()));
        people.add(action.getDoneBy());
        people.add(action.getVerifiedBy());
        people.remove(null);
        return new ActionView(action, investigation.getNumber(), users.findUsers(people), access.today());
    }

    private static Specification<CapaAction> visibleTo(CurrentUser user) {
        if (InvestigationAccess.seesAll(user)) {
            return Specification.unrestricted();
        }
        return (root, query, cb) -> {
            Subquery<UUID> investigated = query.subquery(UUID.class);
            var investigation = investigated.from(Investigation.class);
            investigated.select(investigation.get("id"))
                    .where(cb.equal(investigation.get("investigatorId"), user.userId()));
            return cb.or(cb.equal(root.get("ownerId"), user.userId()),
                    root.get("investigationId").in(investigated));
        };
    }

    private static Specification<CapaAction> matching(ActionFilter filter, CurrentUser user, LocalDate today) {
        Specification<CapaAction> spec = Specification.unrestricted();
        if (filter.investigationId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("investigationId"), filter.investigationId()));
        }
        if (Boolean.TRUE.equals(filter.mine())) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("ownerId"), user.userId()));
        }
        if (Boolean.TRUE.equals(filter.overdue())) {
            spec = spec.and((root, q, cb) -> cb.and(cb.lessThan(root.get("dueDate"), today),
                    root.get("status").in(CapaActionStatus.OPEN, CapaActionStatus.IN_PROGRESS)));
        }
        return spec;
    }
}
