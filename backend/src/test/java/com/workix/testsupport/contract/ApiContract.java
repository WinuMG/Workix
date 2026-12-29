package com.workix.testsupport.contract;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compares API calls with the OpenAPI document (US-15.2, sub-task 15.2.4). It is strict on purpose: a response field,
 * parameter, status or content type that the document does not mention is a problem too, because somebody who writes a
 * client from the document would not know about it. Only extra request fields are fine, because the API ignores them.
 */
class ApiContract {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete");

    private final JsonNode document;
    private final JsonNode requestSchemas;
    private final JsonNode responseSchemas;
    private final SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
    private final Map<String, Schema> compiled = new ConcurrentHashMap<>();

    ApiContract(String openApiDocument) {
        this.document = JSON.readTree(openApiDocument);
        // The validator refuses every address in a reserved domain such as workix.example, which the tests use.
        document.findParents("format").stream().filter(schema -> "email".equals(schema.path("format").asString("")))
                .forEach(schema -> ((ObjectNode) schema).remove("format"));
        this.requestSchemas = document.path("components");
        this.responseSchemas = requestSchemas.deepCopy();
        responseSchemas.path("schemas").forEach(ApiContract::allowNothingElse);
    }

    /** One API call as a test made it. */
    record Call(String method, String pathPattern, Collection<String> queryParameters, String requestType,
                String requestBody, int status, String responseType, String responseBody) {
    }

    /** What does not match; empty when all is well. */
    List<String> check(Call call) {
        JsonNode operation = document.path("paths").path(call.pathPattern())
                .path(call.method().toLowerCase(Locale.ROOT));
        if (operation.isMissingNode()) {
            return List.of("the endpoint is not documented");
        }
        List<String> problems = new ArrayList<>();
        // A refused request may be wrong in any way: that is what the test is about.
        if (call.status() < 400) {
            checkRequest(operation, call, problems);
        }
        checkResponse(operation, call, problems);
        return problems;
    }

    /** All documented operations, as {@code GET /api/v1/equipment}. */
    Set<String> operations() {
        Set<String> operations = new TreeSet<>();
        document.path("paths").properties().forEach(path -> path.getValue().properties().stream()
                .filter(operation -> METHODS.contains(operation.getKey()))
                .forEach(operation -> operations.add(operation.getKey().toUpperCase(Locale.ROOT) + " "
                        + path.getKey())));
        return operations;
    }

    private void checkRequest(JsonNode operation, Call call, List<String> problems) {
        List<String> documented = new ArrayList<>();
        for (JsonNode parameter : operation.path("parameters")) {
            if ("query".equals(parameter.path("in").asString())) {
                documented.add(parameter.path("name").asString());
            }
        }
        // The tenant tests send an organization id with every call to prove that it is ignored.
        documented.add("organizationId");
        call.queryParameters().stream().filter(name -> !documented.contains(name))
                .forEach(name -> problems.add("the query parameter '" + name + "' is not documented"));

        JsonNode body = operation.path("requestBody");
        if (call.requestBody() == null || call.requestBody().isEmpty()) {
            if (body.path("required").asBoolean(false)) {
                problems.add("the request body is documented as required, but the API does without");
            }
            return;
        }
        checkBody("request", requestSchemas, body.path("content"), call.requestType(), call.requestBody(), problems);
    }

    private void checkResponse(JsonNode operation, Call call, List<String> problems) {
        JsonNode responses = operation.path("responses");
        JsonNode response = responses.path(String.valueOf(call.status()));
        if (response.isMissingNode()) {
            response = responses.path(call.status() / 100 + "XX");
        }
        if (response.isMissingNode()) {
            problems.add("the status " + call.status() + " is not documented");
            return;
        }
        boolean documentedBody = !response.path("content").isEmpty();
        boolean hasBody = call.responseBody() != null && !call.responseBody().isEmpty();
        if (hasBody) {
            checkBody("response", responseSchemas, response.path("content"), call.responseType(), call.responseBody(), problems);
        } else if (documentedBody) {
            problems.add("the response has no body, but one is documented");
        }
    }

    private void checkBody(String what, JsonNode schemas, JsonNode content, String type, String body,
            List<String> problems) {
        String mediaType = type == null ? "" : type.replaceFirst(";.*", "").trim();
        Optional<JsonNode> documented = Optional.of(content.path(mediaType)).filter(node -> !node.isMissingNode());
        if (documented.isEmpty()) {
            problems.add("the " + what + " is '" + mediaType + "', which is not documented");
            return;
        }
        if (!mediaType.endsWith("json")) {
            return;
        }
        JsonNode value;
        try {
            value = JSON.readTree(body);
        } catch (JacksonException e) {
            problems.add("the " + what + " is not JSON");
            return;
        }
        JsonNode schema = documented.get().path("schema");
        compiled.computeIfAbsent(what + schema, key -> registry.getSchema(complete(schema, schemas)))
                .validate(value, context -> context.executionConfig(config -> config.formatAssertionsEnabled(true)))
                .forEach(error -> problems.add(what + ": " + error));
    }

    /** The schema with the document's shared schemas beside it, where its references point. */
    private static JsonNode complete(JsonNode schema, JsonNode schemas) {
        ObjectNode complete = schema.isObject() ? ((ObjectNode) schema).deepCopy() : JSON.createObjectNode();
        complete.set("components", schemas);
        return complete;
    }

    private static void allowNothingElse(JsonNode schema) {
        if (schema instanceof ObjectNode object && object.has("properties")
                && !object.has("additionalProperties")) {
            object.put("additionalProperties", false);
        }
    }
}
