package com.workix.organization.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.organization.internal.domain.LocationType;
import com.workix.organization.internal.service.LocationService;
import com.workix.organization.internal.service.LocationService.LocationFilter;
import com.workix.organization.internal.web.OrganizationDtos.CreateLocationRequest;
import com.workix.organization.internal.web.OrganizationDtos.LocationNode;
import com.workix.organization.internal.web.OrganizationDtos.LocationResponse;
import com.workix.organization.internal.web.OrganizationDtos.UpdateLocationRequest;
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

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/locations")
@Tag(name = "Locations", description = "The location hierarchy: site, area, production line (US-03.2)")
class LocationController {

    private final LocationService locations;

    LocationController(LocationService locations) {
        this.locations = locations;
    }

    @GetMapping
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "List locations", description = "Sortable by name, type and createdAt.")
    PageResponse<LocationResponse> list(
            @Parameter(description = "Part of the name") @RequestParam(required = false) String q,
            @RequestParam(required = false) LocationType type,
            @RequestParam(required = false) UUID parentId,
            @RequestParam(required = false) Boolean active,
            @ParameterObject @PageableDefault(sort = "name") Pageable pageable) {
        return PageResponse.of(locations.list(new LocationFilter(q, type, parentId, active), pageable),
                LocationResponse::of);
    }

    @GetMapping("/tree")
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "Every location as a tree", description = "Sites, with their areas and production lines.")
    List<LocationNode> tree() {
        return locations.tree().stream().map(LocationNode::of).toList();
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "Get a location")
    LocationResponse get(@PathVariable UUID id) {
        return LocationResponse.of(locations.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Create a location",
            description = "A site has no parent, an area goes in a site and a production line in an area.")
    LocationResponse create(@Valid @RequestBody CreateLocationRequest request) {
        return LocationResponse.of(locations.create(request.type(), request.parentId(), request.name(),
                request.description()));
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Rename or describe a location", description = "Type and parent cannot change.")
    LocationResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateLocationRequest request) {
        return LocationResponse.of(locations.update(id, request.version(), request.name(), request.description()));
    }

    @PostMapping("/{id}/deactivate")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Deactivate a location",
            description = "Only when every location inside it is deactivated. Locations are never deleted.")
    LocationResponse deactivate(@PathVariable UUID id) {
        return LocationResponse.of(locations.deactivate(id));
    }

    @PostMapping("/{id}/activate")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Activate a location", description = "Its parent must be active.")
    LocationResponse activate(@PathVariable UUID id) {
        return LocationResponse.of(locations.activate(id));
    }
}
