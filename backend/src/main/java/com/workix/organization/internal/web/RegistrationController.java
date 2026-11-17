package com.workix.organization.internal.web;

import com.workix.organization.internal.service.RegistrationService;
import com.workix.organization.internal.service.RegistrationService.Administrator;
import com.workix.organization.internal.web.OrganizationDtos.RegisterOrganizationRequest;
import com.workix.organization.internal.web.OrganizationDtos.RegistrationResponse;
import com.workix.shared.web.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public: a new factory signs up (US-03.4). See {@link RegistrationSecurityConfiguration}. */
@RestController
@Tag(name = "Organization registration", description = "Sign up a new organization")
class RegistrationController {

    static final String PATH = ApiPaths.V1 + "/organizations";

    private final RegistrationService registration;

    RegistrationController(RegistrationService registration) {
        this.registration = registration;
    }

    @PostMapping(PATH)
    @ResponseStatus(HttpStatus.CREATED)
    @SecurityRequirements
    @Operation(summary = "Register a new organization",
            description = "Creates the organization with its factory details, time zone and currency, its six "
                    + "standard roles, and its first System Administrator, who then logs in with the email and "
                    + "password given here. 409 EMAIL_ALREADY_IN_USE when the email belongs to another user.")
    RegistrationResponse register(@Valid @RequestBody RegisterOrganizationRequest request) {
        return RegistrationResponse.of(registration.register(request.organization(), request.timeZone(),
                request.currency(), new Administrator(request.administrator().fullName(),
                        request.administrator().email(), request.administrator().password())));
    }
}
