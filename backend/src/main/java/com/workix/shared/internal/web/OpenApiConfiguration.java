package com.workix.shared.internal.web;

import com.fasterxml.jackson.databind.JavaType;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.core.jackson.TypeNameResolver;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.PropertyCustomizer;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * OpenAPI 3 document for the REST API, served at {@code /v3/api-docs} with Swagger UI at
 * {@code /swagger-ui.html}. Only {@code /api/**} endpoints are documented (see {@code springdoc.*} in
 * {@code application.yml}).
 * <p>
 * The API tests check every request and response against this document (US-15.2), so what it leaves out by default is
 * added here: names that are unique across modules, which values may be null, and the error responses.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    static final String PROBLEM = "Problem";

    private static final Set<Class<? extends Annotation>> REQUIRED = Set.of(NotNull.class, NotBlank.class,
            NotEmpty.class);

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

    @Bean
    ModelResolver openApiModels(ObjectMapperProvider mappers) {
        return new ModelResolver(mappers.jsonMapper(), new ModuleTypeNames()).openapi31(true);
    }

    /** A value that is not marked as required may be null, both in requests and in responses. */
    @Bean
    PropertyCustomizer optionalValuesMayBeNull() {
        return (property, type) -> property == null || isRequired(type) ? property : nullable(property);
    }

    /** Every endpoint can answer with a problem. */
    @Bean
    OpenApiCustomizer errorResponses() {
        return api -> {
            api.getComponents().addSchemas(PROBLEM, problemSchema());
            api.getPaths().values().stream()
                    .flatMap(path -> path.readOperations().stream())
                    .forEach(operation -> operation.getResponses()
                            .addApiResponse("4XX", problem("The request was refused; `code` says why"))
                            .addApiResponse("5XX", problem("Something went wrong on the server")));
        };
    }

    private static boolean isRequired(AnnotatedType type) {
        if (isPrimitive(type.getType())) {
            return true;
        }
        Annotation[] annotations = type.getCtxAnnotations();
        if (annotations != null) {
            for (Annotation annotation : annotations) {
                if (REQUIRED.contains(annotation.annotationType())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isPrimitive(Type type) {
        return type instanceof JavaType java ? java.isPrimitive() : type instanceof Class<?> cls && cls.isPrimitive();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Schema nullable(Schema property) {
        if (property.get$ref() != null) {
            Schema reference = new JsonSchema().$ref(property.get$ref());
            Schema wrapped = new JsonSchema();
            wrapped.setDescription(property.getDescription());
            wrapped.setAnyOf(List.of(reference, new JsonSchema().types(Set.of("null"))));
            return wrapped;
        }
        if (property.getTypes() != null) {
            Set<String> types = new LinkedHashSet<>(property.getTypes());
            types.add("null");
            property.setTypes(types);
        }
        if (property.getEnum() != null && !property.getEnum().contains(null)) {
            List<Object> values = new ArrayList<>(property.getEnum());
            values.add(null);
            property.setEnum(values);
        }
        return property;
    }

    private static ApiResponse problem(String description) {
        return new ApiResponse().description(description).content(new Content().addMediaType(
                org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                new MediaType().schema(new JsonSchema().$ref("#/components/schemas/" + PROBLEM))));
    }

    private static Schema<?> problemSchema() {
        Schema<?> error = object()
                .addProperty("field", text("The field, for example `lines[0].quantity`"))
                .addProperty("message", text("What is wrong with it"));
        error.setRequired(List.of("field", "message"));
        Schema<?> problem = object()
                .addProperty("type", text("Always `about:blank`"))
                .addProperty("title", text("The name of the status"))
                .addProperty("status", new JsonSchema().types(Set.of("integer")))
                .addProperty("detail", text("What happened, for people to read"))
                .addProperty("instance", text("The address that was called"))
                .addProperty("code", text("Stable, for programs to react to, for example `VALIDATION_FAILED`"))
                .addProperty("errors", new JsonSchema().types(Set.of("array")).items(error)
                        .description("Only when the request is not valid: one entry for each problem"));
        problem.setRequired(List.of("title", "status", "code"));
        problem.setDescription("An error (RFC 9457 Problem Details)");
        return problem;
    }

    private static Schema<?> object() {
        return new JsonSchema().types(Set.of("object"));
    }

    private static Schema<?> text(String description) {
        return new JsonSchema().types(Set.of("string")).description(description);
    }

    /**
     * Modules use the same short names, such as {@code CompleteRequest}, and the document would show only one of them.
     * So the name of the class around it goes in front, unless it is already part of the name:
     * {@code WorkOrderDtos.CompleteRequest} becomes {@code WorkOrderCompleteRequest}.
     */
    static class ModuleTypeNames extends TypeNameResolver {

        @Override
        protected String getNameOfClass(Class<?> type) {
            String name = type.getSimpleName();
            Class<?> outer = type.getDeclaringClass();
            if (outer == null) {
                return name;
            }
            String prefix = outer.getSimpleName().replaceFirst("(Dtos|Controller)$", "");
            return name.contains(prefix) ? name : prefix + name;
        }
    }
}
