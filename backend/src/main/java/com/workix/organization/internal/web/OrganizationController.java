package com.workix.organization.internal.web;

import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.organization.internal.service.OrganizationProfileService;
import com.workix.organization.internal.web.OrganizationDtos.OrganizationResponse;
import com.workix.organization.internal.web.OrganizationDtos.SettingsResponse;
import com.workix.organization.internal.web.OrganizationDtos.UpdateOrganizationRequest;
import com.workix.organization.internal.web.OrganizationDtos.UpdateSettingsRequest;
import com.workix.shared.web.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own organization (from the access token): its factory details and settings. */
@RestController
@Tag(name = "Organization", description = "Factory details and organization settings (FR-01, US-03.2)")
class OrganizationController {

    private final OrganizationProfileService profile;

    OrganizationController(OrganizationProfileService profile) {
        this.profile = profile;
    }

    @GetMapping(ApiPaths.V1 + "/organization")
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "Your organization's factory details")
    OrganizationResponse organization() {
        return OrganizationResponse.of(profile.getOrganization());
    }

    @PutMapping(ApiPaths.V1 + "/organization")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Change your organization's factory details")
    OrganizationResponse updateOrganization(@Valid @RequestBody UpdateOrganizationRequest request) {
        return OrganizationResponse.of(profile.updateOrganization(request.version(), request.details()));
    }

    @GetMapping(ApiPaths.V1 + "/settings")
    @RequiresPermission(Permission.ORGANIZATION_READ)
    @Operation(summary = "Your organization's settings")
    SettingsResponse settings() {
        return SettingsResponse.of(profile.getSettings());
    }

    @PutMapping(ApiPaths.V1 + "/settings")
    @RequiresPermission(Permission.ORGANIZATION_MANAGE)
    @Operation(summary = "Change your organization's settings",
            description = "Replaces every setting. The priority weights must add up to exactly 1.00 "
                    + "(422 PRIORITY_WEIGHTS_MUST_TOTAL_ONE).")
    SettingsResponse updateSettings(@Valid @RequestBody UpdateSettingsRequest request) {
        return SettingsResponse.of(profile.updateSettings(request.version(), request.settings()));
    }
}
