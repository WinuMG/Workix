package com.workix.recommendation.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.inventory.CriticalSpares;
import com.workix.inventory.CriticalSpares.SpareStock;
import com.workix.recommendation.RecommendationErrorCode;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.RecommendationSubject;
import com.workix.recommendation.ReviewOutcome;
import com.workix.recommendation.internal.domain.Recommendation;
import com.workix.recommendation.internal.domain.RecommendationAction;
import com.workix.recommendation.internal.domain.RecommendationAction.Work;
import com.workix.recommendation.internal.domain.RecommendationRepository;
import com.workix.recommendation.internal.domain.RecommendationReview;
import com.workix.recommendation.internal.domain.RecommendationReviewRepository;
import com.workix.recommendation.internal.domain.RecommendationRunRepository;
import com.workix.recommendation.internal.service.RecommendationWork.WorkState;
import com.workix.recommendation.internal.service.RuleCheck.Acceptance;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.error.StaleVersionException;
import com.workix.workorder.WorkOrderPriority;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reviewing recommendations: reading them with their evidence, accepting them, which starts their work, rejecting them
 * with a reason (US-13.2), and confirming whether they helped (US-13.4).
 * <p>
 * Who may (access matrix 5.2): {@code RECOMMENDATION_REVIEW} sees and decides everything. Whoever has only
 * {@code RECOMMENDATION_READ}, the inventory manager, sees the stock recommendations, any other is simply not found,
 * and decides them with {@code INVENTORY_MANAGE}.
 */
@Service
public class RecommendationService {

    private final RecommendationRepository recommendations;
    private final RecommendationRunRepository runs;
    private final RecommendationEngine engine;
    private final RecommendationWork work;
    private final RecommendationReviewRepository reviews;
    private final EffectivenessReviews effectiveness;
    private final RecommendationEvents events;
    private final EquipmentCatalog equipment;
    private final CriticalSpares spares;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final EntityManager entityManager;
    private final Clock clock;

    RecommendationService(RecommendationRepository recommendations, RecommendationRunRepository runs,
            RecommendationEngine engine, RecommendationWork work, RecommendationReviewRepository reviews,
            EffectivenessReviews effectiveness, RecommendationEvents events,
            EquipmentCatalog equipment, CriticalSpares spares, UserDirectory users, CurrentUserProvider currentUser,
            EntityManager entityManager, Clock clock) {
        this.recommendations = recommendations;
        this.runs = runs;
        this.engine = engine;
        this.work = work;
        this.reviews = reviews;
        this.effectiveness = effectiveness;
        this.events = events;
        this.equipment = equipment;
        this.spares = spares;
        this.users = users;
        this.currentUser = currentUser;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /**
     * Filters for the list; empty or {@code null} means "any".
     *
     * @param toConfirm only those whose measured effect waits for a manager (US-13.4)
     */
    public record RecommendationFilter(Set<RecommendationStatus> statuses, Set<RecommendationRule> rules,
            Set<WorkOrderPriority> priorities, UUID subjectId, boolean toConfirm) {
    }

    /** The equipment or part it is about: its asset code or part number, and its name. */
    public record Subject(RecommendationSubject type, UUID id, String code, String name) {
    }

    /** @param state empty when the work can no longer be found */
    public record WorkView(RecommendationAction action, WorkState state) {

        public String label() {
            return state == null ? null : state.label();
        }

        public String statusCode() {
            return state == null ? null : state.statusCode();
        }
    }

    /**
     * Whether it helped (US-13.4).
     *
     * @param result    what was measured and confirmed; empty while the 90 days run
     * @param dueOn     the day it is measured; empty once it was
     * @param confirmer who confirmed the result
     */
    public record EffectView(RecommendationReview result, LocalDate dueOn, UserSummary confirmer) {
    }

    /**
     * @param effect     empty until it is completed
     * @param mayReview  whether the caller may accept or reject it now
     * @param mayConfirm whether the caller may confirm its effect now
     */
    public record RecommendationView(Recommendation recommendation, Subject subject, List<WorkView> work,
            UserSummary reviewer, EffectView effect, boolean mayReview, boolean mayConfirm) {
    }

    /**
     * @param pending   waiting for a decision
     * @param urgent    of those, High or Critical
     * @param accepted  accepted and not finished
     * @param toConfirm completed, and the measured effect waits for a manager (US-13.4)
     * @param lastRunAt when the rules last ran on everything; empty before the first night
     */
    public record Summary(long pending, long urgent, long accepted, long toConfirm, Instant lastRunAt) {
    }

    @Transactional(readOnly = true)
    public Page<RecommendationView> list(RecommendationFilter filter, Pageable pageable) {
        CurrentUser user = currentUser.require();
        Page<Recommendation> page = recommendations.findAll(visibleTo(user).and(matching(filter)), pageable);
        List<RecommendationView> views = views(page.getContent(), user);
        Map<UUID, RecommendationView> byId = views.stream()
                .collect(Collectors.toMap(view -> view.recommendation().getId(), view -> view));
        return page.map(found -> byId.get(found.getId()));
    }

    @Transactional(readOnly = true)
    public RecommendationView get(UUID id) {
        CurrentUser user = currentUser.require();
        return view(loadVisible(id, user), user);
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        Specification<Recommendation> visible = visibleTo(currentUser.require());
        Specification<Recommendation> pending = visible.and(withStatus(Set.of(RecommendationStatus.PENDING_REVIEW)));
        return new Summary(recommendations.count(pending),
                recommendations.count(pending.and((root, q, cb) -> root.get("priority")
                        .in(WorkOrderPriority.HIGH, WorkOrderPriority.CRITICAL))),
                recommendations.count(visible.and(withStatus(
                        Set.of(RecommendationStatus.ACCEPTED, RecommendationStatus.IN_PROGRESS)))),
                recommendations.count(visible.and(waitingForConfirmation())),
                runs.findFirstByOrderByRunOnDesc().map(run -> run.getCreatedAt()).orElse(null));
    }

    /**
     * Follows the recommendation (US-13.2): PM_OVERDUE leads to the work orders of the overdue maintenance,
     * a repeat failure and the rules of US-13.3 to an investigation, and a stock recommendation to a draft purchase
     * request, or it is acknowledged.
     *
     * @throws BusinessRuleException {@code PROBLEM_ALREADY_SOLVED} when nothing is left to start
     */
    @Transactional
    public RecommendationView accept(UUID id, long version, String note) {
        CurrentUser user = currentUser.require();
        Recommendation recommendation = loadForReview(id, version, user);
        recommendation.accept(note, user.userId(), clock.instant());
        RuleCheck check = engine.check(recommendation.getRule());
        List<Work> started = check.startWork(recommendation.getSubjectId(),
                new Acceptance(id, user.userId()));
        if (started.isEmpty() && !check.acknowledgedOnly()) {
            throw new BusinessRuleException(RecommendationErrorCode.PROBLEM_ALREADY_SOLVED,
                    "This problem was solved in the meantime; the recommendation expires with the next check.");
        }
        if (!started.isEmpty()) {
            recommendation.startWork(started);
        }
        recommendations.flush();
        events.statusChanged(recommendation, RecommendationStatus.PENDING_REVIEW, RecommendationStatus.ACCEPTED,
                user.userId(), recommendation.getReviewNote());
        if (!started.isEmpty()) {
            events.statusChanged(recommendation, RecommendationStatus.ACCEPTED, user.userId(), null);
        }
        return view(recommendation, user);
    }

    /** Does not follow the recommendation, with a reason. The rule stays quiet about this problem for a while. */
    @Transactional
    public RecommendationView reject(UUID id, long version, String reason) {
        CurrentUser user = currentUser.require();
        Recommendation recommendation = loadForReview(id, version, user);
        recommendation.reject(reason, user.userId(), clock.instant());
        recommendations.flush();
        events.statusChanged(recommendation, RecommendationStatus.PENDING_REVIEW, user.userId(),
                recommendation.getReviewNote());
        return view(recommendation, user);
    }

    /**
     * Confirms whether a completed recommendation helped (US-13.4, sub-task 13.4.2); the manager may decide otherwise
     * than the numbers suggest.
     *
     * @throws BusinessRuleException {@code REVIEW_NOT_READY} before its effect was measured
     */
    @Transactional
    public RecommendationView confirmEffect(UUID id, long version, ReviewOutcome outcome, String note) {
        CurrentUser user = currentUser.require();
        Recommendation recommendation = loadForReview(id, version, user);
        RecommendationReview review = reviews.findByRecommendationId(id).orElse(null);
        if (recommendation.getStatus() == RecommendationStatus.COMPLETED && review == null) {
            throw new BusinessRuleException(RecommendationErrorCode.REVIEW_NOT_READY,
                    "Its effect is measured on " + effectiveness.dueOn(recommendation) + "; confirm the result then.");
        }
        recommendation.effectivenessReviewed();
        review.confirm(outcome, note, user.userId(), clock.instant());
        recommendations.flush();
        events.statusChanged(recommendation, RecommendationStatus.COMPLETED, user.userId(),
                outcome + (review.getConfirmationNote() == null ? "" : ": " + review.getConfirmationNote()));
        return view(recommendation, user);
    }

    /**
     * Checks that the caller may decide and saw the current evidence, and keeps the engine and other reviewers away
     * until the transaction ends.
     */
    private Recommendation loadForReview(UUID id, long version, CurrentUser user) {
        Recommendation recommendation = loadVisible(id, user);
        if (!mayReview(recommendation, user)) {
            throw new AccessDeniedException("You may not decide about "
                    + Recommendation.formatNumber(recommendation.getNumber()) + ".");
        }
        recommendation.checkVersion(version);
        engine.lock(recommendation.getRule(), recommendation.getSubjectId());
        try {
            entityManager.lock(recommendation, LockModeType.PESSIMISTIC_WRITE);
        } catch (OptimisticLockException e) {
            throw new StaleVersionException("Recommendation", id);
        }
        return recommendation;
    }

    private static boolean mayReview(Recommendation recommendation, CurrentUser user) {
        return user.hasPermission(Permission.RECOMMENDATION_REVIEW)
                || recommendation.getSubjectType() == RecommendationSubject.SPARE_PART
                        && user.hasPermission(Permission.INVENTORY_MANAGE);
    }

    private Recommendation loadVisible(UUID id, CurrentUser user) {
        Specification<Recommendation> byId = (root, q, cb) -> cb.equal(root.get("id"), id);
        return recommendations.findOne(byId.and(visibleTo(user)))
                .orElseThrow(() -> NotFoundException.of("Recommendation", id));
    }

    private static Specification<Recommendation> visibleTo(CurrentUser user) {
        return user.hasPermission(Permission.RECOMMENDATION_REVIEW) ? Specification.unrestricted()
                : (root, q, cb) -> cb.equal(root.get("subjectType"), RecommendationSubject.SPARE_PART);
    }

    private static Specification<Recommendation> withStatus(Collection<RecommendationStatus> statuses) {
        return (root, q, cb) -> root.get("status").in(statuses);
    }

    private static Specification<Recommendation> waitingForConfirmation() {
        return (root, q, cb) -> {
            Subquery<Integer> measured = q.subquery(Integer.class);
            Root<RecommendationReview> review = measured.from(RecommendationReview.class);
            measured.select(cb.literal(1)).where(cb.equal(review.get("recommendationId"), root.get("id")));
            return cb.and(cb.equal(root.get("status"), RecommendationStatus.COMPLETED), cb.exists(measured));
        };
    }

    private static Specification<Recommendation> matching(RecommendationFilter filter) {
        Specification<Recommendation> spec = Specification.unrestricted();
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            spec = spec.and(withStatus(filter.statuses()));
        }
        if (filter.rules() != null && !filter.rules().isEmpty()) {
            spec = spec.and((root, q, cb) -> root.get("rule").in(filter.rules()));
        }
        if (filter.priorities() != null && !filter.priorities().isEmpty()) {
            spec = spec.and((root, q, cb) -> root.get("priority").in(filter.priorities()));
        }
        if (filter.subjectId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("subjectId"), filter.subjectId()));
        }
        if (filter.toConfirm()) {
            spec = spec.and(waitingForConfirmation());
        }
        return spec;
    }

    private RecommendationView view(Recommendation recommendation, CurrentUser user) {
        return views(List.of(recommendation), user).getFirst();
    }

    private List<RecommendationView> views(List<Recommendation> found, CurrentUser user) {
        Map<UUID, Subject> subjects = subjects(found);
        Map<UUID, WorkState> states = work.states(
                found.stream().flatMap(recommendation -> recommendation.getActions().stream()).toList());
        Map<UUID, RecommendationReview> effects = reviews.findByRecommendationIdIn(
                        found.stream().filter(RecommendationService::finished).map(Recommendation::getId).toList())
                .stream().collect(Collectors.toMap(RecommendationReview::getRecommendationId, review -> review));
        Map<UUID, UserSummary> people = users.findUsers(Stream.concat(
                        found.stream().map(Recommendation::getReviewedBy),
                        effects.values().stream().map(RecommendationReview::getConfirmedBy))
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return found.stream().map(recommendation -> new RecommendationView(recommendation,
                subjects.getOrDefault(recommendation.getSubjectId(), new Subject(recommendation.getSubjectType(),
                        recommendation.getSubjectId(), null, null)),
                recommendation.getActions().stream()
                        .map(action -> new WorkView(action, states.get(action.getTargetId()))).toList(),
                recommendation.getReviewedBy() == null ? null : people.get(recommendation.getReviewedBy()),
                finished(recommendation) ? effect(recommendation, effects.get(recommendation.getId()), people) : null,
                recommendation.getStatus() == RecommendationStatus.PENDING_REVIEW && mayReview(recommendation, user),
                recommendation.getStatus() == RecommendationStatus.COMPLETED
                        && effects.containsKey(recommendation.getId()) && mayReview(recommendation, user)))
                .toList();
    }

    private EffectView effect(Recommendation recommendation, RecommendationReview result,
            Map<UUID, UserSummary> people) {
        return result == null ? new EffectView(null, effectiveness.dueOn(recommendation), null)
                : new EffectView(result, null,
                        result.getConfirmedBy() == null ? null : people.get(result.getConfirmedBy()));
    }

    private static boolean finished(Recommendation recommendation) {
        return recommendation.getStatus() == RecommendationStatus.COMPLETED
                || recommendation.getStatus() == RecommendationStatus.EFFECTIVENESS_REVIEWED;
    }

    private Map<UUID, Subject> subjects(List<Recommendation> found) {
        Map<UUID, Subject> subjects = new HashMap<>();
        for (EquipmentSummary machine : equipment.findAll(ids(found, RecommendationSubject.EQUIPMENT)).values()) {
            subjects.put(machine.id(), new Subject(RecommendationSubject.EQUIPMENT, machine.id(), machine.assetCode(),
                    machine.name()));
        }
        for (SpareStock part : spares.findAll(ids(found, RecommendationSubject.SPARE_PART)).values()) {
            subjects.put(part.id(), new Subject(RecommendationSubject.SPARE_PART, part.id(), part.partNumber(),
                    part.name()));
        }
        return subjects;
    }

    private static Set<UUID> ids(List<Recommendation> found, RecommendationSubject type) {
        return found.stream().filter(recommendation -> recommendation.getSubjectType() == type)
                .map(Recommendation::getSubjectId).collect(Collectors.toSet());
    }
}
