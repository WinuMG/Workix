package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.CauseStatus;
import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.InvestigationCauseReviewed;
import com.workix.failureanalysis.RootCauseCategory;
import com.workix.failureanalysis.internal.domain.CapaAction;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.InvestigationCause;
import com.workix.failureanalysis.internal.domain.InvestigationCauseRepository;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import jakarta.persistence.criteria.Subquery;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Fishbone analysis (US-10.5): the investigator or a maintenance manager collects possible causes under the six
 * headings and confirms or rules out each one. It stands beside the 5 Whys of the same investigation: the fishbone
 * shows where to look, the 5 Whys follow a cause down to its root. Neither changes the other, and completing still
 * needs the root cause that is marked in the 5 Whys.
 * <p>
 * Causes can be seen by whoever sees the investigation, and changed only while it is still to be done.
 */
@Service
public class FishboneService {

    /** Far more than a readable diagram has; keeps one investigation's causes on one page of the API. */
    static final int MAX_CAUSES = 100;

    private final InvestigationCauseRepository causes;
    private final InvestigationAccess access;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    FishboneService(InvestigationCauseRepository causes, InvestigationAccess access, UserDirectory users,
            CurrentUserProvider currentUser, ApplicationEventPublisher events, Clock clock) {
        this.causes = causes;
        this.access = access;
        this.users = users;
        this.currentUser = currentUser;
        this.events = events;
        this.clock = clock;
    }

    /** Filters for the list; {@code null} means "any". */
    public record CauseFilter(UUID investigationId, CauseStatus status) {
    }

    /** A cause with the people it names. */
    public record CauseView(InvestigationCause cause, Map<UUID, UserSummary> people) {
    }

    @Transactional(readOnly = true)
    public Page<CauseView> list(CauseFilter filter, Pageable pageable) {
        Page<InvestigationCause> page = causes.findAll(visibleTo(currentUser.require()).and(matching(filter)),
                pageable);
        Map<UUID, UserSummary> people = peopleOf(page.getContent());
        return page.map(cause -> new CauseView(cause, people));
    }

    @Transactional(readOnly = true)
    public CauseView get(UUID id) {
        return view(loadVisible(id, currentUser.require()));
    }

    /**
     * Adds a possible cause; work on the investigation has begun.
     *
     * @throws BusinessRuleException {@code TOO_MANY_CAUSES} when the diagram is full
     */
    @Transactional
    public CauseView add(UUID investigationId, RootCauseCategory heading, String description) {
        CurrentUser user = currentUser.require();
        lockForChange(investigationId, user);
        if (causes.countByInvestigationId(investigationId) >= MAX_CAUSES) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.TOO_MANY_CAUSES,
                    "A fishbone diagram has at most " + MAX_CAUSES + " causes.");
        }
        return view(causes.saveAndFlush(new InvestigationCause(investigationId, heading, description,
                user.userId())));
    }

    /** Corrects the wording or the heading of a cause that was not checked yet. */
    @Transactional
    public CauseView update(UUID id, long version, RootCauseCategory heading, String description) {
        CurrentUser user = currentUser.require();
        InvestigationCause cause = loadVisible(id, user);
        lockForChange(cause.getInvestigationId(), user);
        cause.checkVersion(version);
        cause.change(heading, description);
        causes.flush();
        return view(cause);
    }

    /** Confirms a cause, rules it out, or takes the review back so it is possible again. */
    @Transactional
    public CauseView review(UUID id, long version, CauseStatus outcome, String note) {
        CurrentUser user = currentUser.require();
        InvestigationCause cause = loadVisible(id, user);
        Investigation investigation = lockForChange(cause.getInvestigationId(), user);
        cause.checkVersion(version);
        CauseStatus previous = cause.getStatus();
        cause.review(outcome, note, user.userId(), clock.instant());
        causes.flush();
        if (previous != outcome) {
            events.publishEvent(new InvestigationCauseReviewed(UUID.randomUUID(), cause.getOrganizationId(),
                    investigation.getId(), investigation.getNumber(), id, cause.getHeading(), previous, outcome,
                    user.userId()));
        }
        return view(cause);
    }

    /**
     * Locks the investigation, so its fishbone cannot change while it is being completed or cancelled, and checks that
     * the user works on it and that it is still to be done.
     */
    private Investigation lockForChange(UUID investigationId, CurrentUser user) {
        Investigation investigation = access.loadLocked(investigationId, user);
        InvestigationAccess.requireInvestigatorOrManager(investigation, user, "change the fishbone of");
        investigation.workOnFishbone();
        return investigation;
    }

    private InvestigationCause loadVisible(UUID id, CurrentUser user) {
        Specification<InvestigationCause> byId = (root, q, cb) -> cb.equal(root.get("id"), id);
        return causes.findOne(byId.and(visibleTo(user))).orElseThrow(() -> NotFoundException.of("Cause", id));
    }

    private CauseView view(InvestigationCause cause) {
        return new CauseView(cause, peopleOf(List.of(cause)));
    }

    private Map<UUID, UserSummary> peopleOf(List<InvestigationCause> found) {
        Set<UUID> people = new LinkedHashSet<>();
        found.forEach(cause -> {
            people.add(cause.getCreatedBy());
            people.add(cause.getReviewedBy());
        });
        people.remove(null);
        return users.findUsers(people);
    }

    /** The causes of the investigations the user may see, by the rule of {@link InvestigationAccess#visibleTo}. */
    private static Specification<InvestigationCause> visibleTo(CurrentUser user) {
        if (InvestigationAccess.seesAll(user)) {
            return Specification.unrestricted();
        }
        return (root, query, cb) -> {
            Subquery<UUID> investigated = query.subquery(UUID.class);
            var investigation = investigated.from(Investigation.class);
            investigated.select(investigation.get("id"))
                    .where(cb.equal(investigation.get("investigatorId"), user.userId()));
            Subquery<UUID> owned = query.subquery(UUID.class);
            var action = owned.from(CapaAction.class);
            owned.select(action.get("investigationId")).where(cb.equal(action.get("ownerId"), user.userId()));
            return cb.or(root.get("investigationId").in(investigated), root.get("investigationId").in(owned));
        };
    }

    private static Specification<InvestigationCause> matching(CauseFilter filter) {
        Specification<InvestigationCause> spec = Specification.unrestricted();
        if (filter.investigationId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("investigationId"), filter.investigationId()));
        }
        if (filter.status() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), filter.status()));
        }
        return spec;
    }
}
