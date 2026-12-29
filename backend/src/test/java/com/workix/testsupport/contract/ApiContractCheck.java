package com.workix.testsupport.contract;

import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.ConfigurableMockMvcBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.HandlerMapping;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Checks <b>every</b> call that any test makes through {@link MockMvc} against the OpenAPI document, without a word
 * about it in the test. A test fails when the API and its document do not agree; see {@link ApiContract}.
 */
@Component
class ApiContractCheck implements MockMvcBuilderCustomizer {

    private static final String API = "/api/";
    /** Endpoints that exist only in tests. */
    private static final String TEST_API = "/api/v1/test/";
    /** The same in every test application, and making it takes a moment. */
    private static volatile ApiContract contract;

    private final WebApplicationContext application;

    ApiContractCheck(WebApplicationContext application) {
        this.application = application;
    }

    @Override
    public void customize(ConfigurableMockMvcBuilder<?> builder) {
        builder.alwaysDo(this::check);
    }

    private void check(MvcResult result) throws Exception {
        MockHttpServletRequest request = result.getRequest();
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        // Without a pattern the request never reached an endpoint: not logged in, or an unknown address.
        if (pattern == null || !pattern.toString().startsWith(API) || pattern.toString().startsWith(TEST_API)
                || request.isAsyncStarted()) {
            return;
        }
        MockHttpServletResponse response = result.getResponse();
        ApiContract.Call call = new ApiContract.Call(request.getMethod(), pattern.toString(),
                request.getParameterMap().keySet(), request.getContentType(),
                request.getContentAsByteArray() == null ? null
                        : new String(request.getContentAsByteArray(), StandardCharsets.UTF_8),
                response.getStatus(), response.getContentType(),
                response.getContentAsString(StandardCharsets.UTF_8));
        List<String> problems = contract(application).check(call);
        if (!problems.isEmpty()) {
            throw new AssertionError(Stream.concat(
                    Stream.of("%s %s (%d) does not match the OpenAPI document:".formatted(call.method(),
                            call.pathPattern(), call.status())), problems.stream().distinct().limit(20))
                    .reduce((a, b) -> a + "\n  - " + b).orElseThrow());
        }
    }

    static ApiContract contract(WebApplicationContext application) throws Exception {
        ApiContract current = contract;
        if (current == null) {
            synchronized (ApiContractCheck.class) {
                current = contract;
                if (current == null) {
                    current = new ApiContract(MockMvcBuilders.webAppContextSetup(application).build()
                            .perform(get("/v3/api-docs")).andReturn().getResponse()
                            .getContentAsString(StandardCharsets.UTF_8));
                    contract = current;
                }
            }
        }
        return current;
    }
}
