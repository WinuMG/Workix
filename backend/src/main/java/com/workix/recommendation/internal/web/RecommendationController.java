package com.workix.recommendation.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.recommendation.RecommendationRule;
import com.workix.recommendation.RecommendationStatus;
import com.workix.recommendation.internal.domain.Recommendation;
import com.workix.recommendation.internal.service.RecommendationService;
import com.workix.recommendation.internal.service.RecommendationService.RecommendationFilter;
import com.workix.recommendation.internal.web.RecommendationDtos.AcceptRequest;
import com.workix.recommendation.internal.web.RecommendationDtos.ConfirmEffectRequest;
import com.workix.recommendation.internal.web.RecommendationDtos.RecommendationResponse;
import com.workix.recommendation.internal.web.RecommendationDtos.RejectRequest;
import com.workix.recommendation.internal.web.RecommendationDtos.SummaryResponse;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import com.workix.workorder.WorkOrderPriority;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.data.core.TypeInformation;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/recommendations")
@Tag(name = "Recommendations", description = "What the rules recommend, and what was decided (US-13.1 to US-13.4)")
class RecommendationController {

    private static final String WHO = " Needs RECOMMENDATION_REVIEW; stock recommendations also INVENTORY_MANAGE.";

    /** Most urgent first; the id makes the order the same on every page. */
    private static final List<Sort.Order> MOST_URGENT = List.of(Sort.Order.desc("priorityRank"),
            Sort.Order.desc("generatedAt"), Sort.Order.desc("id"));

    /** Sortable properties: the API name and the entity property behind it. */
    private static final Map<String, String> SORTABLE = Map.of("priority", "priorityRank", "generatedAt",
            "generatedAt", "number", "number");

    private final RecommendationService recommendations;

    RecommendationController(RecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    @GetMapping
    @RequiresPermission(Permission.RECOMMENDATION_READ)
    @Operation(summary = "List recommendations", description = """
            Highest priority first, then the newest; sortable by priority, generatedAt and number. Without \
            RECOMMENDATION_REVIEW only the stock recommendations. toConfirm=true lists those whose measured effect \
            waits to be confirmed.""")
    PageResponse<RecommendationResponse> list(
            @RequestParam(name = "status", required = false) Set<RecommendationStatus> statuses,
            @RequestParam(name = "rule", required = false) Set<RecommendationRule> rules,
            @RequestParam(name = "priority", required = false) Set<WorkOrderPriority> priorities,
            @RequestParam(required = false) UUID subjectId,
            @RequestParam(defaultValue = "false") boolean toConfirm, @ParameterObject Pageable pageable) {
        return PageResponse.of(recommendations.list(
                new RecommendationFilter(statuses, rules, priorities, subjectId, toConfirm), sorted(pageable)),
                RecommendationResponse::of);
    }

    @GetMapping("/summary")
    @RequiresPermission(Permission.RECOMMENDATION_READ)
    @Operation(summary = "Count the recommendations to decide and in progress")
    SummaryResponse summary() {
        return SummaryResponse.of(recommendations.summary());
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.RECOMMENDATION_READ)
    @Operation(summary = "Get one recommendation with its evidence and the work it led to")
    RecommendationResponse get(@PathVariable UUID id) {
        return RecommendationResponse.of(recommendations.get(id));
    }

    @PostMapping("/{id}/accept")
    @RequiresPermission(Permission.RECOMMENDATION_READ)
    @Operation(summary = "Accept a recommendation", description = """
            Overdue maintenance leads to its work orders and a repeat failure to its investigation; the recommendation \
            is completed when they are finished. The trend, corrective work and downtime cost recommendations open an \
            investigation of the equipment. A stock recommendation leads to a draft purchase request, or is only \
            acknowledged when enough is on order, and is completed when enough is in stock again. 422 PROBLEM_ALREADY_SOLVED when nothing is \
            left to start.""" + WHO)
    RecommendationResponse accept(@PathVariable UUID id, @Valid @RequestBody AcceptRequest request) {
        return RecommendationResponse.of(recommendations.accept(id, request.version(), request.note()));
    }

    @PostMapping("/{id}/reject")
    @RequiresPermission(Permission.RECOMMENDATION_READ)
    @Operation(summary = "Reject a recommendation with a reason", description = """
            The same problem is not recommended again for 30 days, unless it goes away and comes back.""" + WHO)
    RecommendationResponse reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest request) {
        return RecommendationResponse.of(recommendations.reject(id, request.version(), request.reason()));
    }

    @PostMapping("/{id}/effectiveness")
    @RequiresPermission(Permission.RECOMMENDATION_READ)
    @Operation(summary = "Confirm whether a completed recommendation helped", description = """
            The effect is measured 90 days after the completion; the outcome may differ from the suggested one. \
            422 REVIEW_NOT_READY before that.""" + WHO)
    RecommendationResponse confirmEffect(@PathVariable UUID id, @Valid @RequestBody ConfirmEffectRequest request) {
        return RecommendationResponse.of(recommendations.confirmEffect(id, request.version(), request.outcome(),
                request.note()));
    }

    /**
     * Turns the requested sort into entity properties. Others than {@link #SORTABLE} are rejected (400), so a sort can
     * never join the actions and repeat rows.
     */
    private static Pageable sorted(Pageable pageable) {
        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : pageable.getSort()) {
            String property = SORTABLE.get(order.getProperty());
            if (property == null) {
                throw new PropertyReferenceException(order.getProperty(), TypeInformation.of(Recommendation.class),
                        List.of());
            }
            orders.add(new Sort.Order(order.getDirection(), property));
        }
        for (Sort.Order tieBreaker : MOST_URGENT) {
            if (orders.stream().noneMatch(order -> order.getProperty().equals(tieBreaker.getProperty()))) {
                orders.add(tieBreaker);
            }
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
    }
}
