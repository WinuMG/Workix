package com.workix.testsupport.contract;

import com.workix.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The OpenAPI document covers the whole API and explains it (US-15.2). That the API really answers as the document
 * says is checked with every call of every other test ({@link ApiContractCheck}); here is the proof that this check
 * notices differences.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiContractIT {

    private static final String CATEGORY = """
            {"id": "0195f3a0-0000-7000-8000-00000000000a", "name": "Pumps", "description": null, "active": true,
             "createdAt": "2026-01-05T08:00:00Z", "updatedAt": "2026-01-05T08:00:00Z", "version": 0%s}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    private String document;
    private ApiContract contract;

    @BeforeEach
    void readDocument() throws Exception {
        document = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        contract = new ApiContract(document);
    }

    @Test
    void everyEndpointIsDocumented() {
        Set<String> endpoints = new TreeSet<>();
        for (RequestMappingInfo mapping : requestMappingHandlerMapping.getHandlerMethods().keySet()) {
            for (String path : mapping.getPatternValues()) {
                for (RequestMethod method : mapping.getMethodsCondition().getMethods()) {
                    endpoints.add(method + " " + path);
                }
            }
        }
        endpoints.removeIf(endpoint -> !endpoint.contains(" /api/"));

        assertThat(endpoints).hasSizeGreaterThan(150);
        assertThat(contract.operations()).containsExactlyElementsOf(endpoints);
    }

    @Test
    void everyOperationSaysWhatItDoes() {
        List<String> incomplete = new ArrayList<>();
        JsonNode api = JsonMapper.builder().build().readTree(document);
        api.path("paths").properties().forEach(path -> path.getValue().properties().forEach(operation -> {
            JsonNode details = operation.getValue();
            boolean onlyInTests = path.getKey().startsWith("/api/v1/test/");
            if (!onlyInTests && (details.path("summary").asString("").isBlank() || details.path("tags").isEmpty())) {
                incomplete.add(operation.getKey() + " " + path.getKey());
            }
        }));

        assertThat(incomplete).as("operations without a summary or tag").isEmpty();
    }

    @Test
    void correctAnswersPass() {
        assertThat(contract.check(answer(200, "application/json", CATEGORY.formatted("")))).isEmpty();
        assertThat(contract.check(answer(404, "application/problem+json",
                "{\"title\": \"Not Found\", \"status\": 404, \"code\": \"NOT_FOUND\"}"))).isEmpty();
    }

    @Test
    void differencesAreFound() {
        assertThat(contract.check(answer(200, "application/json", CATEGORY.formatted(", \"colour\": \"red\""))))
                .as("a field that is not documented").singleElement().asString().contains("colour");
        assertThat(contract.check(answer(200, "application/json",
                CATEGORY.formatted("").replace("\"active\": true", "\"active\": \"yes\""))))
                .as("another type").singleElement().asString().contains("active");
        assertThat(contract.check(answer(200, "text/plain", "Pumps"))).as("another format").isNotEmpty();
        assertThat(contract.check(answer(202, "application/json", CATEGORY.formatted(""))))
                .as("another status").containsExactly("the status 202 is not documented");
        assertThat(contract.check(answer(404, "application/problem+json", "{\"title\": \"Not Found\", \"status\": 404}")))
                .as("a problem without a code").singleElement().asString().contains("code");
        assertThat(contract.check(new ApiContract.Call("GET", "/api/v1/equipment", List.of("colour"), null, null, 200,
                "application/json", "{}"))).as("a query parameter that is not documented")
                .contains("the query parameter 'colour' is not documented");
    }

    private static ApiContract.Call answer(int status, String type, String body) {
        return new ApiContract.Call("GET", "/api/v1/equipment-categories/{id}", List.of(), null, null, status, type,
                body);
    }
}
