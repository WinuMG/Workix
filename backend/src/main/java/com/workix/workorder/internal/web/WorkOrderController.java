package com.workix.workorder.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.service.WorkOrderService;
import com.workix.workorder.internal.service.WorkOrderService.WorkOrderFilter;
import com.workix.workorder.internal.web.WorkOrderDtos.AssignWorkOrderRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.CreateWorkOrderRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.TechnicianResponse;
import com.workix.workorder.internal.web.WorkOrderDtos.UpdateWorkOrderRequest;
import com.workix.workorder.internal.web.WorkOrderDtos.WorkOrderResponse;
import com.workix.workorder.internal.web.WorkOrderDtos.WorkOrderSummaryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.data.core.TypeInformation;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/work-orders")
@Tag(name = "Work orders", description = "Create, plan and assign work orders (US-05.1)")
class WorkOrderController {

    /** Sortable properties: the API name and the entity property behind it ({@code priority} is special). */
    private static final Set<String> SORTABLE = Set.of("priority", "dueDate", "createdAt", "updatedAt", "number",
            "title", "status");

    /**
     * FR-07: priority class, then score (highest first), then due date, then creation time. The id makes the order
     * total, so paging never repeats or skips an order.
     */
    private static final List<Sort.Order> PRIORITY_ORDER = List.of(Sort.Order.desc("priorityRank"),
            Sort.Order.desc("priorityScoreRank"), Sort.Order.asc("dueDate"), Sort.Order.asc("createdAt"),
            Sort.Order.asc("id"));

    private final WorkOrderService workOrders;

    WorkOrderController(WorkOrderService workOrders) {
        this.workOrders = workOrders;
    }

    @GetMapping
    @RequiresPermission(Permission.WORK_ORDER_READ)
    @Operation(summary = "List work orders", description = """
            By default, and with sort=priority, sorted by priority class, then score (highest first), then due date \
            (earliest first, none last), then creation time (FR-07). Also sortable by dueDate, createdAt, updatedAt, \
            number, title and status. Repeat status, priority or type to match any of several values.""")
    PageResponse<WorkOrderSummaryResponse> list(
            @Parameter(description = "Part of the title, or the work order number (42, WO-000042)")
            @RequestParam(required = false) String q,
            @RequestParam(name = "status", required = false) Set<WorkOrderStatus> statuses,
            @RequestParam(name = "priority", required = false) Set<WorkOrderPriority> priorities,
            @RequestParam(name = "type", required = false) Set<WorkOrderType> types,
            @RequestParam(required = false) UUID equipmentId,
            @Parameter(description = "Orders this technician is on, as lead or helper")
            @RequestParam(required = false) UUID technicianId,
            @Parameter(description = "Due on or after this date")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueFrom,
            @Parameter(description = "Due on or before this date")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueTo,
            @ParameterObject Pageable pageable) {
        WorkOrderFilter filter =
                new WorkOrderFilter(q, statuses, priorities, types, equipmentId, technicianId, dueFrom, dueTo);
        return PageResponse.of(workOrders.list(filter, priorityOrder(pageable)), WorkOrderSummaryResponse::of);
    }

    @GetMapping("/technicians")
    @RequiresPermission(Permission.WORK_ORDER_MANAGE)
    @Operation(summary = "List the technicians work orders can be assigned to",
            description = "Active users of the organization who may execute work orders, by name.")
    List<TechnicianResponse> technicians() {
        return workOrders.technicians().stream().map(TechnicianResponse::of).toList();
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.WORK_ORDER_READ)
    @Operation(summary = "Get one work order with its checklist, technicians and status history")
    WorkOrderResponse get(@PathVariable UUID id) {
        return WorkOrderResponse.of(workOrders.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.WORK_ORDER_MANAGE)
    @Operation(summary = "Create a work order", description = """
            The order is OPEN, or ASSIGNED when an assignment is given. Retired equipment is rejected \
            (422 EQUIPMENT_RETIRED).""")
    WorkOrderResponse create(@Valid @RequestBody CreateWorkOrderRequest request) {
        return WorkOrderResponse.of(workOrders.create(request.toInput()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.WORK_ORDER_MANAGE)
    @Operation(summary = "Change the plan of a work order",
            description = "Title, description, instructions, priority, due date and checklist; only while the order "
                    + "is OPEN or ASSIGNED (otherwise 409 INVALID_STATE_TRANSITION).")
    WorkOrderResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateWorkOrderRequest request) {
        return WorkOrderResponse.of(workOrders.update(id, request.version(), request.toPlan()));
    }

    @PostMapping("/{id}/assign")
    @RequiresPermission(Permission.WORK_ORDER_MANAGE)
    @Operation(summary = "Assign or reassign technicians", description = """
            On an OPEN order, sets the lead technician and helpers and makes it ASSIGNED. On an ASSIGNED, IN_PROGRESS \
            or ON_HOLD order, replaces them and keeps the status. The change is kept in the status history and the \
            technicians who got a new role are notified.""")
    WorkOrderResponse assign(@PathVariable UUID id, @Valid @RequestBody AssignWorkOrderRequest request) {
        return WorkOrderResponse.of(workOrders.assign(id, request.version(), request.leadTechnicianId(),
                request.helpers(), request.reason()));
    }

    /**
     * Turns the requested sort into entity properties: {@code priority} becomes the FR-07 order, and the FR-07 order
     * always follows as the tie-breaker. Properties outside {@link #SORTABLE} are rejected (400), so a sort can never
     * join the checklist or history and repeat rows.
     */
    private static Pageable priorityOrder(Pageable pageable) {
        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : pageable.getSort()) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new PropertyReferenceException(order.getProperty(), TypeInformation.of(WorkOrder.class),
                        List.of());
            }
            if (order.getProperty().equals("priority")) {
                orders.add(new Sort.Order(order.getDirection(), "priorityRank"));
                orders.add(new Sort.Order(order.getDirection(), "priorityScoreRank"));
            } else {
                orders.add(order);
            }
        }
        for (Sort.Order tieBreaker : PRIORITY_ORDER) {
            if (orders.stream().noneMatch(order -> order.getProperty().equals(tieBreaker.getProperty()))) {
                orders.add(tieBreaker);
            }
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
    }
}
