package com.workix.inventory.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.inventory.internal.service.SupplierService;
import com.workix.inventory.internal.service.SupplierService.SupplierFilter;
import com.workix.inventory.internal.web.PurchasingDtos.CreateSupplierRequest;
import com.workix.inventory.internal.web.PurchasingDtos.SupplierResponse;
import com.workix.inventory.internal.web.PurchasingDtos.UpdateSupplierRequest;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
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
@RequestMapping(ApiPaths.V1 + "/suppliers")
@Tag(name = "Suppliers", description = "Where spare parts are bought (US-09.3)")
class SupplierController {

    private final SupplierService suppliers;

    SupplierController(SupplierService suppliers) {
        this.suppliers = suppliers;
    }

    @GetMapping
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Search suppliers", description = "Sortable by name and createdAt.")
    PageResponse<SupplierResponse> list(
            @Parameter(description = "Part of the name, contact, email or phone number")
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean active,
            @ParameterObject @PageableDefault(sort = "name") Pageable pageable) {
        return PageResponse.of(suppliers.list(new SupplierFilter(q, active), pageable), SupplierResponse::of);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.INVENTORY_READ)
    @Operation(summary = "Get one supplier")
    SupplierResponse get(@PathVariable UUID id) {
        return SupplierResponse.of(suppliers.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Add a supplier", description = """
            Names are unique in the organization (409 SUPPLIER_NAME_TAKEN).""")
    SupplierResponse create(@Valid @RequestBody CreateSupplierRequest request) {
        return SupplierResponse.of(suppliers.create(request.toDetails()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Edit a supplier")
    SupplierResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateSupplierRequest request) {
        return SupplierResponse.of(suppliers.update(id, request.version(), request.toDetails()));
    }

    @PostMapping("/{id}/deactivate")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Deactivate a supplier", description = """
            Nothing new can be ordered there. It stays on its parts and past purchase requests.""")
    SupplierResponse deactivate(@PathVariable UUID id) {
        return SupplierResponse.of(suppliers.deactivate(id));
    }

    @PostMapping("/{id}/activate")
    @RequiresPermission(Permission.INVENTORY_MANAGE)
    @Operation(summary = "Activate a supplier again")
    SupplierResponse activate(@PathVariable UUID id) {
        return SupplierResponse.of(suppliers.activate(id));
    }
}
