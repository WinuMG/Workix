package com.workix.inventory.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.inventory.PurchaseRequestStatus;
import com.workix.inventory.internal.service.PurchaseRequestService;
import com.workix.inventory.internal.service.PurchaseRequestService.RequestFilter;
import com.workix.inventory.internal.web.PurchasingDtos.ApproveRequest;
import com.workix.inventory.internal.web.PurchasingDtos.CreatePurchaseRequest;
import com.workix.inventory.internal.web.PurchasingDtos.EndRequest;
import com.workix.inventory.internal.web.PurchasingDtos.OrderRequest;
import com.workix.inventory.internal.web.PurchasingDtos.PurchaseRequestListItem;
import com.workix.inventory.internal.web.PurchasingDtos.PurchaseRequestResponse;
import com.workix.inventory.internal.web.PurchasingDtos.PurchaseSummaryResponse;
import com.workix.inventory.internal.web.PurchasingDtos.ReceiveRequest;
import com.workix.inventory.internal.web.PurchasingDtos.RejectRequest;
import com.workix.inventory.internal.web.PurchasingDtos.SubmitRequest;
import com.workix.inventory.internal.web.PurchasingDtos.SuggestionResponse;
import com.workix.inventory.internal.web.PurchasingDtos.UpdatePurchaseRequest;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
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

import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/purchase-requests")
@Tag(name = "Purchase requests", description = "Buying spare parts, from the draft to the delivery (US-09.4)")
class PurchaseRequestController {

    private final PurchaseRequestService requests;

    PurchaseRequestController(PurchaseRequestService requests) {
        this.requests = requests;
    }

    @GetMapping
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Search purchase requests", description = """
            Newest first by default; sortable by number, status, neededBy, expectedOn and createdAt.""")
    PageResponse<PurchaseRequestListItem> list(
            @Parameter(description = "A number (42 or PR-000042) or part of the reason, order number or supplier")
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Set<PurchaseRequestStatus> status,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) UUID partId,
            @Parameter(description = "Only what the caller requested")
            @RequestParam(defaultValue = "false") boolean mine,
            @ParameterObject @PageableDefault(sort = "number", direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(requests.list(new RequestFilter(q, status, supplierId, partId, mine), pageable),
                PurchaseRequestListItem::of);
    }

    @GetMapping("/summary")
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Count the purchase requests of each step and value what is on order")
    PurchaseSummaryResponse summary() {
        return PurchaseSummaryResponse.of(requests.summary());
    }

    @GetMapping("/suggestions")
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "What to order now", description = """
            The parts at or below their minimum stock, critical spares first. The suggested quantity fills the part \
            up to its maximum stock, counting what is on order; without a maximum it is the reorder quantity.""")
    List<SuggestionResponse> suggestions() {
        return requests.suggestions().stream().map(SuggestionResponse::of).toList();
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Get one purchase request with its lines and what the caller may do with it")
    PurchaseRequestResponse get(@PathVariable UUID id) {
        return PurchaseRequestResponse.of(requests.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.PURCHASE_REQUEST_CREATE)
    @Operation(summary = "Draft a purchase request")
    PurchaseRequestResponse create(@Valid @RequestBody CreatePurchaseRequest request) {
        return PurchaseRequestResponse.of(requests.create(request.toDraft()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.PURCHASE_REQUEST_CREATE)
    @Operation(summary = "Edit a draft", description = """
            The requester, or an inventory manager. Only while it is a draft.""")
    PurchaseRequestResponse update(@PathVariable UUID id, @Valid @RequestBody UpdatePurchaseRequest request) {
        return PurchaseRequestResponse.of(requests.update(id, request.version(), request.toDraft()));
    }

    @PostMapping("/{id}/submit")
    @RequiresPermission(Permission.PURCHASE_REQUEST_CREATE)
    @Operation(summary = "Submit a draft for approval", description = "The requester, or an inventory manager.")
    PurchaseRequestResponse submit(@PathVariable UUID id, @Valid @RequestBody SubmitRequest request) {
        return PurchaseRequestResponse.of(requests.submit(id, request.version()));
    }

    @PostMapping("/{id}/approve")
    @RequiresPermission(Permission.PURCHASE_REQUEST_APPROVE)
    @Operation(summary = "Approve a submitted request", description = """
            Nobody approves their own request (422 OWN_PURCHASE_REQUEST).""")
    PurchaseRequestResponse approve(@PathVariable UUID id, @Valid @RequestBody ApproveRequest request) {
        return PurchaseRequestResponse.of(requests.approve(id, request.version(), request.note()));
    }

    @PostMapping("/{id}/reject")
    @RequiresPermission(Permission.PURCHASE_REQUEST_APPROVE)
    @Operation(summary = "Reject a submitted request with a reason")
    PurchaseRequestResponse reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest request) {
        return PurchaseRequestResponse.of(requests.reject(id, request.version(), request.reason()));
    }

    @PostMapping("/{id}/cancel")
    @RequiresPermission(Permission.PURCHASE_REQUEST_CREATE)
    @Operation(summary = "Cancel a request before it is ordered", description = """
            The requester, or an inventory manager.""")
    PurchaseRequestResponse cancel(@PathVariable UUID id, @Valid @RequestBody EndRequest request) {
        return PurchaseRequestResponse.of(requests.cancel(id, request.version(), request.reason()));
    }

    @PostMapping("/{id}/order")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Record that an approved request was ordered from a supplier")
    PurchaseRequestResponse order(@PathVariable UUID id, @Valid @RequestBody OrderRequest request) {
        return PurchaseRequestResponse.of(requests.order(id, request.version(), request.supplierId(),
                request.reference(), request.expectedOn()));
    }

    @PostMapping("/{id}/receipts")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Receive a delivery into stock", description = """
            Books a receipt for every line and updates the parts' average cost, all or nothing. More than was ordered \
            is refused (422 RECEIPT_EXCEEDS_ORDER). Several deliveries are possible.""")
    PurchaseRequestResponse receive(@PathVariable UUID id, @Valid @RequestBody ReceiveRequest request) {
        return PurchaseRequestResponse.of(requests.receive(id, request.version(), request.toArrivals(),
                request.reference(), request.notes()));
    }

    @PostMapping("/{id}/close")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Close a request", description = """
            Once everything arrived, or with a reason when the rest will not come (422 CLOSING_REASON_REQUIRED).""")
    PurchaseRequestResponse close(@PathVariable UUID id, @Valid @RequestBody EndRequest request) {
        return PurchaseRequestResponse.of(requests.close(id, request.version(), request.reason()));
    }
}
