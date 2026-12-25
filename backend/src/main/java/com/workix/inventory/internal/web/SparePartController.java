package com.workix.inventory.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.inventory.internal.service.SparePartService;
import com.workix.inventory.internal.service.SparePartService.PartFilter;
import com.workix.inventory.internal.web.InventoryDtos.AdjustmentRequest;
import com.workix.inventory.internal.web.InventoryDtos.CreatePartRequest;
import com.workix.inventory.internal.web.InventoryDtos.MovementResponse;
import com.workix.inventory.internal.web.InventoryDtos.PartResponse;
import com.workix.inventory.internal.web.InventoryDtos.PartSummaryResponse;
import com.workix.inventory.internal.web.InventoryDtos.ReceiptRequest;
import com.workix.inventory.internal.web.InventoryDtos.UpdatePartRequest;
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

import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/parts")
@Tag(name = "Spare parts", description = "Spare parts and stock movements (US-09.1)")
class SparePartController {

    private final SparePartService parts;

    SparePartController(SparePartService parts) {
        this.parts = parts;
    }

    @GetMapping
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Search spare parts", description = """
            Sortable by partNumber, name, category, quantityOnHand and createdAt. lowStock=true lists the active \
            parts whose available stock is at or below their minimum stock.""")
    PageResponse<PartResponse> list(
            @Parameter(description = "Part of the part number, name, description, category or storage location")
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "false") boolean lowStock,
            @ParameterObject @PageableDefault(sort = "partNumber") Pageable pageable) {
        return PageResponse.of(parts.list(new PartFilter(q, category, active, lowStock), pageable),
                PartResponse::of);
    }

    @GetMapping("/summary")
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Count active, low and out-of-stock parts and value the stock")
    PartSummaryResponse summary() {
        return PartSummaryResponse.of(parts.summary());
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Get one spare part with its stock")
    PartResponse get(@PathVariable UUID id) {
        return PartResponse.of(parts.get(id));
    }

    @GetMapping("/{id}/movements")
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "The part's stock movements", description = "Newest first by default.")
    PageResponse<MovementResponse> movements(@PathVariable UUID id,
            @ParameterObject @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(parts.movements(id, pageable), MovementResponse::of);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Register a spare part", description = """
            Part numbers are unique in the organization (409 PART_NUMBER_TAKEN). An opening quantity is recorded as \
            the first receipt.""")
    PartResponse create(@Valid @RequestBody CreatePartRequest request) {
        return PartResponse.of(parts.create(request.toDetails(), request.toOpening()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Edit a spare part's details", description = "Stock changes through receipts and adjustments.")
    PartResponse update(@PathVariable UUID id, @Valid @RequestBody UpdatePartRequest request) {
        return PartResponse.of(parts.update(id, request.version(), request.toDetails()));
    }

    @PostMapping("/{id}/receipts")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Receive stock", description = "Updates the quantity on hand and the moving average cost.")
    PartResponse receive(@PathVariable UUID id, @Valid @RequestBody ReceiptRequest request) {
        return PartResponse.of(parts.receive(id, request.toReceipt()));
    }

    @PostMapping("/{id}/adjustments")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Adjust stock", description = """
            After a count, damage or loss. Stock reserved for work orders cannot be adjusted away \
            (422 STOCK_INSUFFICIENT); the database never lets stock go below zero.""")
    PartResponse adjust(@PathVariable UUID id, @Valid @RequestBody AdjustmentRequest request) {
        return PartResponse.of(parts.adjust(id, request.toAdjustment()));
    }
}
