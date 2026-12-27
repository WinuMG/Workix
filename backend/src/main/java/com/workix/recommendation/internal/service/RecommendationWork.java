package com.workix.recommendation.internal.service;

import com.workix.failureanalysis.InvestigationDirectory;
import com.workix.failureanalysis.InvestigationDirectory.InvestigationSummary;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.inventory.DraftPurchaseRequests;
import com.workix.inventory.DraftPurchaseRequests.PurchaseRequestSummary;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.internal.domain.ActionStatus;
import com.workix.recommendation.internal.domain.ActionType;
import com.workix.recommendation.internal.domain.Recommendation;
import com.workix.recommendation.internal.domain.RecommendationAction;
import com.workix.recommendation.internal.domain.RecommendationRepository;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import com.workix.workorder.WorkOrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Follows the work accepted recommendations led to (US-13.2, sub-task 13.2.1): when all of it is finished, the
 * recommendation is completed. It reads the current status of the work instead of the one in an event, so events that
 * arrive twice or late change nothing.
 */
@Component
class RecommendationWork {

    private static final Logger log = LoggerFactory.getLogger(RecommendationWork.class);

    private final RecommendationRepository recommendations;
    private final WorkOrderDirectory workOrders;
    private final InvestigationDirectory investigations;
    private final ObjectProvider<DraftPurchaseRequests> purchaseRequests;
    private final RecommendationEvents events;
    private final TransactionTemplate transactions;
    private final Clock clock;

    RecommendationWork(RecommendationRepository recommendations, WorkOrderDirectory workOrders,
            InvestigationDirectory investigations, ObjectProvider<DraftPurchaseRequests> purchaseRequests,
            RecommendationEvents events,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.recommendations = recommendations;
        this.workOrders = workOrders;
        this.investigations = investigations;
        this.purchaseRequests = purchaseRequests;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * What some work is called and where it is.
     *
     * @param statusCode the work order's or investigation's own status
     * @param result     what that means for the recommendation
     */
    record WorkState(String label, String statusCode, ActionStatus result) {
    }

    /** A work order or investigation moved on: the recommendations waiting for it follow. */
    void follow(ActionType type, UUID targetId) {
        recommendations.findIdsWaitingFor(type, targetId).forEach(this::update);
    }

    /**
     * Looks at the work of every recommendation in progress, in case an event never told about it.
     *
     * @return how many failed
     */
    int followAll() {
        int failed = 0;
        for (UUID id : recommendations.findIdsByStatus(RecommendationStatus.IN_PROGRESS)) {
            try {
                update(id);
            } catch (RuntimeException e) {
                log.error("Could not follow the work of recommendation {}", id, e);
                failed++;
            }
        }
        return failed;
    }

    private void update(UUID id) {
        transactions.executeWithoutResult(status -> recommendations.findLockedById(id).ifPresent(this::update));
    }

    private void update(Recommendation recommendation) {
        Instant now = clock.instant();
        Map<UUID, WorkState> states = states(recommendation.getActions());
        for (RecommendationAction action : recommendation.getActions()) {
            WorkState state = states.get(action.getTargetId());
            if (state != null) {
                recommendation.workFinished(action, state.result(), now);
            }
        }
        RecommendationStatus previous = recommendation.getStatus();
        if (recommendation.closeWhenWorkIsFinished(now)) {
            recommendations.flush();
            events.statusChanged(recommendation, previous, null, recommendation.getClosingNote());
        }
    }

    /** The state of each piece of work by its id; work that is not found is left out. */
    Map<UUID, WorkState> states(Collection<RecommendationAction> actions) {
        Map<ActionType, Set<UUID>> ids = actions.stream().collect(Collectors.groupingBy(RecommendationAction::getType,
                Collectors.mapping(RecommendationAction::getTargetId, Collectors.toSet())));
        Map<UUID, WorkState> states = new HashMap<>();
        workOrders.findAll(ids.getOrDefault(ActionType.WORK_ORDER, Set.of())).values()
                .forEach(order -> states.put(order.id(), of(order)));
        investigations.findAll(ids.getOrDefault(ActionType.INVESTIGATION, Set.of())).values()
                .forEach(investigation -> states.put(investigation.id(), of(investigation)));
        Set<UUID> requested = ids.getOrDefault(ActionType.PURCHASE_REQUEST, Set.of());
        if (!requested.isEmpty()) {
            purchaseRequests.ifAvailable(requests -> requests.findAll(requested).values()
                    .forEach(request -> states.put(request.id(), of(request))));
        }
        return states;
    }

    /** Never done by itself: the recommendation is completed when the part is back in stock, not when it is ordered. */
    private static WorkState of(PurchaseRequestSummary request) {
        return new WorkState(request.numberLabel(), request.status(),
                request.withdrawn() ? ActionStatus.CANCELLED : ActionStatus.OPEN);
    }

    /** Verified and closed, not only done: closing is what moves the maintenance schedule on. */
    private static WorkState of(WorkOrderSummary order) {
        return new WorkState(order.numberLabel(), order.status().name(),
                order.status() == WorkOrderStatus.CLOSED ? ActionStatus.DONE
                        : order.status() == WorkOrderStatus.CANCELLED ? ActionStatus.CANCELLED : ActionStatus.OPEN);
    }

    private static WorkState of(InvestigationSummary investigation) {
        return new WorkState(investigation.numberLabel(), investigation.status().name(),
                investigation.status() == InvestigationStatus.COMPLETED ? ActionStatus.DONE
                        : investigation.status() == InvestigationStatus.CANCELLED ? ActionStatus.CANCELLED
                        : ActionStatus.OPEN);
    }

    /** Whether work of this status can finish a recommendation. */
    static boolean isFinal(WorkOrderStatus status) {
        return List.of(WorkOrderStatus.CLOSED, WorkOrderStatus.CANCELLED).contains(status);
    }
}
