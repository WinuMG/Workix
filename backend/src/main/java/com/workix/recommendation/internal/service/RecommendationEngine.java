package com.workix.recommendation.internal.service;

import com.workix.organization.OrganizationSettingsLookup;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.internal.domain.Finding;
import com.workix.recommendation.internal.domain.Recommendation;
import com.workix.recommendation.internal.domain.RecommendationRepository;
import com.workix.shared.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The recommendation engine (US-13.1, sub-task 13.1.2). For a rule and a subject it compares what the rule finds now
 * with the recommendation that exists: a new problem gets a recommendation, a known one has its evidence updated, and
 * one that is gone expires.
 * <p>
 * Rule and subject are decided under an advisory lock, so the nightly run and an event at the same moment cannot both
 * raise one; the database allows only one open recommendation per rule and subject anyway. Everything is safe to run
 * again. Call it inside the organization's scope.
 */
@Service
class RecommendationEngine {

    private static final Logger log = LoggerFactory.getLogger(RecommendationEngine.class);

    private final Map<RecommendationRule, RuleCheck> checks = new EnumMap<>(RecommendationRule.class);
    private final RecommendationRepository recommendations;
    private final RecommendationEvents events;
    private final OrganizationSettingsLookup settings;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final Duration quietAfterRejection;

    RecommendationEngine(List<RuleCheck> checks, RecommendationRepository recommendations,
            RecommendationEvents events, OrganizationSettingsLookup settings,
            PlatformTransactionManager transactionManager, Clock clock,
            @Value("${workix.recommendation.quiet-after-rejection:30d}") Duration quietAfterRejection) {
        checks.forEach(check -> this.checks.put(check.rule(), check));
        this.recommendations = recommendations;
        this.events = events;
        this.settings = settings;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.quietAfterRejection = quietAfterRejection;
    }

    RuleCheck check(RecommendationRule rule) {
        RuleCheck check = checks.get(rule);
        if (check == null) {
            throw new IllegalStateException("No check for rule " + rule);
        }
        return check;
    }

    /**
     * Runs every rule on all of the organization's equipment and parts. Each subject has its own transaction; one that
     * fails is logged and does not stop the others.
     *
     * @return how many subjects or rules failed
     */
    int runAll() {
        int failed = 0;
        for (RuleCheck check : checks.values()) {
            Set<UUID> subjects;
            try {
                subjects = new LinkedHashSet<>(check.candidates());
                subjects.addAll(recommendations.findSubjectsToFollow(check.rule(), RecommendationStatus.OPEN));
            } catch (RuntimeException e) {
                log.error("Rule {} could not run", check.rule(), e);
                failed++;
                continue;
            }
            for (UUID subject : subjects) {
                try {
                    evaluate(check.rule(), subject);
                } catch (RuntimeException e) {
                    log.error("Rule {} failed for {}", check.rule(), subject, e);
                    failed++;
                }
            }
        }
        return failed;
    }

    /** Runs one rule on one subject: at once when something happened to it, or as part of the nightly run. */
    void evaluate(RecommendationRule rule, UUID subjectId) {
        transactions.executeWithoutResult(status -> decide(rule, subjectId, true));
    }

    /** Like {@link #evaluate}, but only updates or expires a recommendation that exists. */
    void recheck(RecommendationRule rule, UUID subjectId) {
        transactions.executeWithoutResult(status -> decide(rule, subjectId, false));
    }

    private void decide(RecommendationRule rule, UUID subjectId, boolean mayRaise) {
        lock(rule, subjectId);
        Recommendation latest = recommendations.findFirstByRuleAndSubjectIdOrderByNumberDesc(rule, subjectId)
                .orElse(null);
        Optional<Finding> finding = check(rule).check(subjectId);
        Instant now = clock.instant();
        if (finding.isEmpty()) {
            if (latest != null) {
                clear(latest, now);
            }
        } else if (latest != null && latest.getStatus().isOpen()) {
            latest.update(finding.get(), now);
        } else if (mayRaise && (latest == null || !keepsQuiet(latest, now))) {
            raise(rule, subjectId, finding.get(), now);
        }
    }

    /** Rejected a short while ago, or completed so recently that the rule still sees the time before. */
    private boolean keepsQuiet(Recommendation latest, Instant now) {
        return switch (latest.getStatus()) {
            case COMPLETED, EFFECTIVENESS_REVIEWED -> LocalDate.ofInstant(now, settings.timeZone())
                    .isBefore(check(latest.getRule()).quietUntil(
                            LocalDate.ofInstant(latest.getClosedAt(), settings.timeZone())));
            default -> latest.keepsQuiet(quietAfterRejection, now);
        };
    }

    private void clear(Recommendation latest, Instant now) {
        RecommendationStatus previous = latest.getStatus();
        if (latest.conditionCleared(now)) {
            recommendations.flush();
            events.statusChanged(latest, previous, null, latest.getClosingNote());
        }
    }

    private void raise(RecommendationRule rule, UUID subjectId, Finding finding, Instant now) {
        recommendations.lockUntilCommit("recommendation_number:" + organization());
        Recommendation raised = recommendations.saveAndFlush(new Recommendation(
                recommendations.findHighestNumber() + 1, rule, subjectId, finding, now));
        events.generated(raised);
        log.info("Recommended {} for {} {}", rule, raised.getSubjectType(), subjectId);
    }

    /** Holds the rule and subject until the transaction ends; whoever decides about them takes it first. */
    void lock(RecommendationRule rule, UUID subjectId) {
        recommendations.lockUntilCommit("recommendation:" + organization() + ":" + rule + ":" + subjectId);
    }

    private static String organization() {
        return TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("Recommendations need an organization scope"))
                .toString();
    }
}
