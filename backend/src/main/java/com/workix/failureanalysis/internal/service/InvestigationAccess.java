package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.internal.domain.CapaAction;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.InvestigationRepository;
import com.workix.identity.CurrentUser;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.error.StaleVersionException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Loading investigations for reading and changing them, and who may do what (access matrix 5.2, US-10.2), shared by
 * the investigation and CAPA services.
 * <p>
 * Maintenance managers ({@code FAILURE_INVESTIGATE}) and people who see full reports ({@code REPORT_VIEW}, factory
 * managers) see every investigation. Everyone else with {@code FAILURE_READ}, technicians, sees only the
 * investigations they are the investigator of or own an action in; any other is simply not found.
 */
@Component
class InvestigationAccess {

    private final InvestigationRepository investigations;
    private final UserDirectory users;
    private final OrganizationSettingsLookup settings;
    private final EntityManager entityManager;
    private final Clock clock;

    InvestigationAccess(InvestigationRepository investigations, UserDirectory users,
            OrganizationSettingsLookup settings, EntityManager entityManager, Clock clock) {
        this.investigations = investigations;
        this.users = users;
        this.settings = settings;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    static boolean seesAll(CurrentUser user) {
        return user.hasPermission(Permission.FAILURE_INVESTIGATE) || user.hasPermission(Permission.REPORT_VIEW);
    }

    static boolean isManager(CurrentUser user) {
        return user.hasPermission(Permission.FAILURE_INVESTIGATE);
    }

    /** Only the investigations the user may see. */
    static Specification<Investigation> visibleTo(CurrentUser user) {
        if (seesAll(user)) {
            return Specification.unrestricted();
        }
        return (root, query, cb) -> {
            Subquery<UUID> owned = query.subquery(UUID.class);
            var action = owned.from(CapaAction.class);
            owned.select(action.get("investigationId"))
                    .where(cb.equal(action.get("ownerId"), user.userId()));
            return cb.or(cb.equal(root.get("investigatorId"), user.userId()), root.get("id").in(owned));
        };
    }

    /** An investigation the user may see; others are not found. */
    Investigation loadVisible(UUID id, CurrentUser user) {
        Specification<Investigation> byId = (root, q, cb) -> cb.equal(root.get("id"), id);
        return investigations.findOne(byId.and(visibleTo(user))).orElseThrow(() -> notFound(id));
    }

    /**
     * Loads an investigation the user wants to change, checks that they saw its current version and locks it with a
     * new version until the transaction ends: of two changes at the same moment the second gets 409. A change to the
     * 5 Whys or the findings (rows of other tables) takes a new version too.
     */
    Investigation loadForChange(UUID id, long version, CurrentUser user) {
        Investigation investigation = loadVisible(id, user);
        investigation.checkVersion(version);
        try {
            entityManager.lock(investigation, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        } catch (OptimisticLockException e) {
            throw new StaleVersionException("Investigation", id);
        }
        return investigation;
    }

    /** Loads and locks an investigation for a change that carries no version (findings, actions). */
    Investigation loadLocked(UUID id, CurrentUser user) {
        loadVisible(id, user);
        return investigations.findLockedById(id).orElseThrow(() -> notFound(id));
    }

    /** The investigator works the investigation; a maintenance manager may too. */
    static void requireInvestigatorOrManager(Investigation investigation, CurrentUser user, String action) {
        if (!investigation.isInvestigator(user.userId()) && !isManager(user)) {
            throw new AccessDeniedException("Only the investigator or a maintenance manager may " + action + " "
                    + Investigation.formatNumber(investigation.getNumber()) + ".");
        }
    }

    /**
     * An investigator or action owner must be an active user who can open failure analysis.
     *
     * @throws BusinessRuleException {@code UNKNOWN_INVESTIGATOR} otherwise
     */
    UserSummary requireParticipant(UUID userId) {
        UserSummary person = users.findUsers(List.of(userId)).get(userId);
        if (person == null || !person.active() || !person.hasPermission(Permission.FAILURE_READ)) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.UNKNOWN_INVESTIGATOR,
                    "Choose an active user who can see failure investigations.");
        }
        return person;
    }

    /** @throws BusinessRuleException {@code DUE_DATE_IN_PAST} for a date before today */
    void requireNotPast(LocalDate dueDate) {
        if (dueDate.isBefore(today())) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.DUE_DATE_IN_PAST,
                    "The due date cannot be in the past.");
        }
    }

    /** Today in the factory's time zone: what "overdue" is measured against. */
    LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), settings.timeZone());
    }

    static NotFoundException notFound(UUID id) {
        return NotFoundException.of("Investigation", id);
    }
}
