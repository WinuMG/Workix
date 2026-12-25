package com.workix.inventory.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.inventory.internal.service.WorkOrderPartService;
import com.workix.inventory.internal.service.WorkOrderPartService.LineFilter;
import com.workix.inventory.internal.web.InventoryDtos.AddWorkOrderPartRequest;
import com.workix.inventory.internal.web.InventoryDtos.QuantityRequest;
import com.workix.inventory.internal.web.InventoryDtos.ReleaseRequest;
import com.workix.inventory.internal.web.InventoryDtos.WorkOrderPartResponse;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/work-order-parts")
@Tag(name = "Work order parts", description = "Reserve, issue and return parts for work orders (US-09.2)")
class WorkOrderPartController {

    private static final String WHO = " Only the lead technician of the order or a manager (WORK_ORDER_MANAGE).";

    private final WorkOrderPartService lines;

    WorkOrderPartController(WorkOrderPartService lines) {
        this.lines = lines;
    }

    @GetMapping
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "List parts on work orders", description = """
            Filter by workOrderId (an order's parts) or partId (where a part is reserved or issued). Each line \
            carries the part's current stock.""")
    PageResponse<WorkOrderPartResponse> list(
            @RequestParam(required = false) UUID workOrderId,
            @RequestParam(required = false) UUID partId,
            @ParameterObject @PageableDefault(sort = "createdAt") Pageable pageable) {
        return PageResponse.of(lines.list(new LineFilter(workOrderId, partId), pageable),
                WorkOrderPartResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Get one part line of a work order")
    WorkOrderPartResponse get(@PathVariable UUID id) {
        return WorkOrderPartResponse.of(lines.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Add a part to a work order", description = """
            For unfinished orders. Reserves the quantity at once unless reserve is false; 422 STOCK_INSUFFICIENT \
            when not enough is available. Adding a part already on the order adds to its line.""" + WHO)
    WorkOrderPartResponse add(@Valid @RequestBody AddWorkOrderPartRequest request) {
        return WorkOrderPartResponse.of(lines.add(request.workOrderId(), request.partId(), request.quantity(),
                request.reserve() == null || request.reserve()));
    }

    @PostMapping("/{id}/reserve")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Reserve more of the part for the order", description = """
            The part's row is locked, so two people can never both take the last item.""" + WHO)
    WorkOrderPartResponse reserve(@PathVariable UUID id, @Valid @RequestBody QuantityRequest request) {
        return WorkOrderPartResponse.of(lines.reserve(id, request.quantity()));
    }

    @PostMapping("/{id}/issue")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Issue parts to the order", description = """
            While the order is assigned, in progress or on hold. Takes the order's reservation first, then free \
            stock; recorded as a stock movement at the average cost.""" + WHO)
    WorkOrderPartResponse issue(@PathVariable UUID id, @Valid @RequestBody QuantityRequest request) {
        return WorkOrderPartResponse.of(lines.issue(id, request.quantity()));
    }

    @PostMapping("/{id}/return")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Return unused parts to stock", description = """
            Until the order is closed or cancelled, at the cost they were issued at.""" + WHO)
    WorkOrderPartResponse giveBack(@PathVariable UUID id, @Valid @RequestBody QuantityRequest request) {
        return WorkOrderPartResponse.of(lines.giveBack(id, request.quantity()));
    }

    @PostMapping("/{id}/release")
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Release reserved parts", description = """
            Without a quantity, releases everything reserved for the line. Closing or cancelling the order releases \
            what is left automatically.""" + WHO)
    WorkOrderPartResponse release(@PathVariable UUID id, @Valid @RequestBody(required = false) ReleaseRequest request) {
        return WorkOrderPartResponse.of(lines.release(id, request == null ? null : request.quantity()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(Permission.WORK_ORDER_EXECUTE)
    @Operation(summary = "Remove a part added by mistake", description = """
            Releases its reservation. Lines with parts issued stay (422 PART_ALREADY_ISSUED).""" + WHO)
    void remove(@PathVariable UUID id) {
        lines.remove(id);
    }
}
