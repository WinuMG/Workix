package com.workix.equipment.internal.web;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.internal.service.EquipmentService;
import com.workix.equipment.internal.service.EquipmentService.EquipmentFilter;
import com.workix.equipment.internal.web.EquipmentDtos.ChangeStatusRequest;
import com.workix.equipment.internal.web.EquipmentDtos.CreateEquipmentRequest;
import com.workix.equipment.internal.web.EquipmentDtos.EquipmentResponse;
import com.workix.equipment.internal.web.EquipmentDtos.EquipmentSummaryResponse;
import com.workix.equipment.internal.web.EquipmentDtos.RetireEquipmentRequest;
import com.workix.equipment.internal.web.EquipmentDtos.UpdateEquipmentRequest;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import com.workix.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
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

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/equipment")
@Tag(name = "Equipment", description = "The equipment registry (US-04.1)")
class EquipmentController {

    private final EquipmentService equipment;

    EquipmentController(EquipmentService equipment) {
        this.equipment = equipment;
    }

    @GetMapping
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "Search equipment", description = """
            Sortable by name, assetCode, criticality (Low to Critical), status, installationDate, warrantyExpiry and \
            createdAt. Repeat status or criticality to match any of several values.""")
    PageResponse<EquipmentResponse> list(
            @Parameter(description = "Part of the name, asset code, serial number, manufacturer or model")
            @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID departmentId,
            @Parameter(description = "A site or area also finds the equipment in the locations inside it")
            @RequestParam(required = false) UUID locationId,
            @RequestParam(name = "status", required = false) Set<EquipmentStatus> statuses,
            @RequestParam(name = "criticality", required = false) Set<Criticality> criticalities,
            @ParameterObject @PageableDefault(sort = "name") Pageable pageable) {
        EquipmentFilter filter = new EquipmentFilter(q, categoryId, departmentId, locationId, statuses, criticalities);
        return PageResponse.of(equipment.list(filter, naturalOrder(pageable)), EquipmentResponse::of);
    }

    @GetMapping("/summary")
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "Count equipment by status")
    EquipmentSummaryResponse summary() {
        return EquipmentSummaryResponse.of(equipment.summary());
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.EQUIPMENT_READ)
    @Operation(summary = "Get one piece of equipment")
    EquipmentResponse get(@PathVariable UUID id) {
        return EquipmentResponse.of(equipment.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Register equipment", description = "New equipment is RUNNING.")
    EquipmentResponse create(@Valid @RequestBody CreateEquipmentRequest request) {
        return EquipmentResponse.of(equipment.create(request.toInput()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Edit equipment", description = "Retired equipment cannot be edited (422 EQUIPMENT_RETIRED).")
    EquipmentResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateEquipmentRequest request) {
        return EquipmentResponse.of(equipment.update(id, request.version(), request.toInput()));
    }

    @PostMapping("/{id}/retire")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Retire equipment",
            description = "Equipment is never deleted. Retired equipment keeps its history and becomes read-only.")
    EquipmentResponse retire(@PathVariable UUID id, @Valid @RequestBody RetireEquipmentRequest request) {
        return EquipmentResponse.of(equipment.retire(id, request.version(), request.reason()));
    }

    @PostMapping("/{id}/status")
    @RequiresPermission(Permission.EQUIPMENT_MANAGE)
    @Operation(summary = "Change the status of equipment by hand",
            description = "Sets RUNNING, STOPPED or UNDER_MAINTENANCE (US-04.4). Every change is audited with who "
                    + "made it and the reason. Retired equipment cannot change; retiring has its own action.")
    EquipmentResponse changeStatus(@PathVariable UUID id, @Valid @RequestBody ChangeStatusRequest request) {
        return EquipmentResponse.of(equipment.changeStatus(id, request.version(), request.status(),
                request.reason()));
    }

    /** Criticality is stored as text; its database rank sorts it Low, Medium, High, Critical instead of A to Z. */
    private static Pageable naturalOrder(Pageable pageable) {
        if (pageable.getSort().getOrderFor("criticality") == null) {
            return pageable;
        }
        Sort sort = Sort.by(pageable.getSort().stream()
                .map(order -> order.getProperty().equals("criticality") ? order.withProperty("criticalityRank") : order)
                .toList());
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }
}
