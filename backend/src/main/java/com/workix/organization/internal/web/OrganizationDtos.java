package com.workix.organization.internal.web;

import com.workix.organization.internal.domain.Department;
import com.workix.organization.internal.domain.FactoryDetails;
import com.workix.organization.internal.domain.Location;
import com.workix.organization.internal.domain.LocationType;
import com.workix.organization.internal.domain.Organization;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.organization.internal.domain.ValidCurrency;
import com.workix.organization.internal.domain.ValidTimeZone;
import com.workix.organization.internal.service.LocationService;
import com.workix.organization.internal.service.RegistrationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the organization endpoints. */
final class OrganizationDtos {

    private OrganizationDtos() {
    }

    // --- Registration -------------------------------------------------------------------------------------------

    record RegisterOrganizationRequest(
            @NotNull @Valid FactoryDetails organization,
            @NotBlank @ValidTimeZone String timeZone,
            @NotBlank @ValidCurrency String currency,
            @NotNull @Valid AdministratorRequest administrator) {
    }

    record AdministratorRequest(
            @NotBlank @Size(max = 200) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12, max = 128) String password) {

        /** Never print the password, for example in logs. */
        @Override
        public String toString() {
            return "AdministratorRequest[email=" + email + "]";
        }
    }

    /** The administrator logs in with the email and password they registered with. */
    record RegistrationResponse(UUID organizationId, String name, UUID administratorId) {

        static RegistrationResponse of(RegistrationService.Registration registration) {
            return new RegistrationResponse(registration.organizationId(), registration.name(),
                    registration.administratorId());
        }
    }

    // --- Organization and settings ------------------------------------------------------------------------------

    record UpdateOrganizationRequest(@NotNull @Valid FactoryDetails details, @NotNull Long version) {
    }

    /** @param id the organization's id (the {@code organizationId} of every record it owns) */
    record OrganizationResponse(UUID id, FactoryDetails details, Instant createdAt, Instant updatedAt, long version) {

        static OrganizationResponse of(Organization organization) {
            return new OrganizationResponse(organization.getOrganizationId(), organization.details(),
                    organization.getCreatedAt(), organization.getUpdatedAt(), organization.getVersion());
        }
    }

    record UpdateSettingsRequest(@NotNull @Valid SettingsValues settings, @NotNull Long version) {
    }

    record SettingsResponse(SettingsValues settings, Instant updatedAt, long version) {

        static SettingsResponse of(OrganizationSettings settings) {
            return new SettingsResponse(settings.values(), settings.getUpdatedAt(), settings.getVersion());
        }
    }

    // --- Departments --------------------------------------------------------------------------------------------

    private static final String CODE_PATTERN = "^\\s*$|^[A-Za-z0-9][A-Za-z0-9_-]*$";
    private static final String CODE_MESSAGE = "may only contain letters, digits, '-' and '_'";

    record CreateDepartmentRequest(
            @NotBlank @Size(max = 100) String name,
            @Size(max = 20) @Pattern(regexp = CODE_PATTERN, message = CODE_MESSAGE) String code,
            @Size(max = 500) String description,
            @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal downtimeCostPerHour) {
    }

    record UpdateDepartmentRequest(
            @NotBlank @Size(max = 100) String name,
            @Size(max = 20) @Pattern(regexp = CODE_PATTERN, message = CODE_MESSAGE) String code,
            @Size(max = 500) String description,
            @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal downtimeCostPerHour,
            @NotNull Long version) {
    }

    /**
     * @param downtimeCostPerHour used for equipment without its own rate; empty means the organization default
     */
    record DepartmentResponse(UUID id, String name, String code, String description, BigDecimal downtimeCostPerHour,
            boolean active, Instant createdAt, Instant updatedAt, long version) {

        static DepartmentResponse of(Department department) {
            return new DepartmentResponse(department.getId(), department.getName(), department.getCode(),
                    department.getDescription(), department.getDowntimeCostPerHour(), department.isActive(),
                    department.getCreatedAt(), department.getUpdatedAt(), department.getVersion());
        }
    }

    // --- Locations ----------------------------------------------------------------------------------------------

    /** @param parentId empty for a site; a site for an area; an area for a production line */
    record CreateLocationRequest(
            @NotNull LocationType type,
            UUID parentId,
            @NotBlank @Size(max = 100) String name,
            @Size(max = 500) String description) {
    }

    record UpdateLocationRequest(
            @NotBlank @Size(max = 100) String name,
            @Size(max = 500) String description,
            @NotNull Long version) {
    }

    /** @param path the names from the site down to this location, for example "Main plant / Packaging / Line 2" */
    record LocationResponse(UUID id, LocationType type, UUID parentId, String name, String description,
            String path, boolean active, Instant createdAt, Instant updatedAt, long version) {

        static LocationResponse of(Location location) {
            return new LocationResponse(location.getId(), location.getType(),
                    location.getParent() == null ? null : location.getParent().getId(), location.getName(),
                    location.getDescription(), location.path(), location.isActive(), location.getCreatedAt(),
                    location.getUpdatedAt(), location.getVersion());
        }
    }

    record LocationNode(UUID id, LocationType type, String name, String description, boolean active, long version,
            List<LocationNode> children) {

        static LocationNode of(LocationService.Node node) {
            Location location = node.location();
            return new LocationNode(location.getId(), location.getType(), location.getName(),
                    location.getDescription(), location.isActive(), location.getVersion(),
                    node.children().stream().map(LocationNode::of).toList());
        }
    }
}
