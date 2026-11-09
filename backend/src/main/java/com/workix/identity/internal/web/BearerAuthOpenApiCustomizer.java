package com.workix.identity.internal.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

/**
 * Adds the bearer token scheme to the API documentation, so Swagger UI shows an "Authorize" button.
 */
@Component
class BearerAuthOpenApiCustomizer implements OpenApiCustomizer {

    static final String SCHEME = "bearerAuth";

    @Override
    public void customise(io.swagger.v3.oas.models.OpenAPI openApi) {
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        openApi.getComponents().addSecuritySchemes(SCHEME, new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description("Access token from POST /api/v1/auth/login"));
        openApi.addSecurityItem(new SecurityRequirement().addList(SCHEME));
    }
}
