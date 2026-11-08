package com.workix.shared.internal.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 document for the REST API, served at {@code /v3/api-docs} with Swagger UI at
 * {@code /swagger-ui.html}. Only {@code /api/**} endpoints are documented (see {@code springdoc.*} in
 * {@code application.yml}).
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    @Bean
    OpenAPI workixOpenApi(@Value("${workix.api.version:v1}") String apiVersion) {
        return new OpenAPI().info(new Info()
                .title("Workix API")
                .version(apiVersion)
                .description("""
                        Industrial maintenance and operations management API.

                        Conventions: base path /api/v1; paging with page (zero-based), size (default 20, \
                        max 100) and sort (property,asc|desc); errors are RFC 9457 Problem Details \
                        (application/problem+json) with a stable `code` field and, for validation \
                        failures, an `errors` list."""));
    }
}
