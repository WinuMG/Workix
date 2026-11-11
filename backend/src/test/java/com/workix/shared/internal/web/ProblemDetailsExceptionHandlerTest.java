package com.workix.shared.internal.web;

import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.ErrorCode;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.error.StaleVersionException;
import com.workix.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.core.PropertyPath;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the API error contract (RFC 9457 + {@code code} + {@code errors}) and the paging conventions
 * through a test-only controller. Security filters are switched off here: login and permission responses are
 * covered by the identity module's tests, and {@link SecurityProblems} below covers their error format.
 */
@WebMvcTest(controllers = ProblemDetailsExceptionHandlerTest.TestController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(ProblemDetailsExceptionHandlerTest.TestController.class)
class ProblemDetailsExceptionHandlerTest {

    @Autowired
    MockMvc mvc;

    private ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.code").value(code));
    }

    @Nested
    class DomainExceptions {

        @Test
        void notFoundReturns404() throws Exception {
            expectProblem(mvc.perform(get("/test/not-found")), 404, "NOT_FOUND")
                    .andExpect(jsonPath("$.detail").value("Equipment 42 was not found."))
                    .andExpect(jsonPath("$.instance").value("/test/not-found"));
        }

        @Test
        void businessRuleReturns422WithModuleSpecificCode() throws Exception {
            expectProblem(mvc.perform(get("/test/business-rule")), 422, "STOCK_INSUFFICIENT")
                    .andExpect(jsonPath("$.detail").value("Only 2 units available."));
        }

        @Test
        void invalidTransitionReturns409() throws Exception {
            expectProblem(mvc.perform(get("/test/transition")), 409, "INVALID_STATE_TRANSITION")
                    .andExpect(jsonPath("$.detail").value("Cannot start work order in status CLOSED."));
        }

        @Test
        void staleClientVersionReturns409() throws Exception {
            expectProblem(mvc.perform(get("/test/stale-client")), 409, "STALE_VERSION");
        }
    }

    @Nested
    class PersistenceExceptions {

        @Test
        void optimisticLockFailureReturns409StaleVersion() throws Exception {
            expectProblem(mvc.perform(get("/test/optimistic-lock")), 409, "STALE_VERSION");
        }

        @Test
        void dataIntegrityViolationReturns409WithoutLeakingSql() throws Exception {
            expectProblem(mvc.perform(get("/test/integrity")), 409, "DATA_CONFLICT")
                    .andExpect(jsonPath("$.detail").value("The change conflicts with existing data."))
                    .andExpect(content().string(not(containsString("uk_equipment_asset_code"))));
        }
    }

    @Nested
    class RequestProblems {

        @Test
        void invalidBodyReturns400WithFieldErrors() throws Exception {
            expectProblem(mvc.perform(post("/test/items")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"\",\"quantity\":0}")), 400, "VALIDATION_FAILED")
                    .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("name", "quantity")))
                    .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
        }

        @Test
        void invalidRequestParameterReturns400WithFieldErrors() throws Exception {
            expectProblem(mvc.perform(get("/test/count").param("count", "0")), 400, "VALIDATION_FAILED")
                    .andExpect(jsonPath("$.errors[0].field").value("count"));
        }

        @Test
        void malformedJsonReturns400() throws Exception {
            expectProblem(mvc.perform(post("/test/items")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{not json")), 400, "MALFORMED_REQUEST");
        }

        @Test
        void invalidUuidInPathReturns400() throws Exception {
            expectProblem(mvc.perform(get("/test/items/not-a-uuid")), 400, "MALFORMED_REQUEST");
        }

        @Test
        void unsupportedMediaTypeReturns415() throws Exception {
            expectProblem(mvc.perform(post("/test/items")
                    .contentType(MediaType.TEXT_PLAIN)
                    .content("x")), 415, "UNSUPPORTED_MEDIA_TYPE");
        }

        @Test
        void unknownRouteReturns404() throws Exception {
            expectProblem(mvc.perform(get("/test/does-not-exist")), 404, "NOT_FOUND")
                    .andExpect(jsonPath("$.detail").value("No endpoint GET /test/does-not-exist."));
        }

        @Test
        void wrongMethodReturns405() throws Exception {
            expectProblem(mvc.perform(delete("/test/not-found")), 405, "METHOD_NOT_ALLOWED");
        }

        @Test
        void unknownSortPropertyReturns400() throws Exception {
            expectProblem(mvc.perform(get("/test/page").param("sort", "password,asc")), 400, "INVALID_SORT_PROPERTY")
                    .andExpect(jsonPath("$.detail").value("Cannot sort by 'password'."));
        }
    }

    @Nested
    class SecurityProblems {

        @Test
        void authenticationFailureReturns401() throws Exception {
            expectProblem(mvc.perform(get("/test/unauthenticated")), 401, "AUTHENTICATION_REQUIRED")
                    .andExpect(jsonPath("$.detail").value("Log in to continue."));
        }

        @Test
        void accessDeniedReturns403() throws Exception {
            expectProblem(mvc.perform(get("/test/forbidden")), 403, "ACCESS_DENIED")
                    .andExpect(jsonPath("$.detail").value("You do not have permission to do this."));
        }
    }

    @Test
    void unexpectedErrorReturns500WithoutInternalDetails() throws Exception {
        expectProblem(mvc.perform(get("/test/unexpected")), 500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(content().string(not(containsString("secret internal detail"))));
    }

    @Nested
    class Paging {

        @Test
        void defaultsToFirstPageOf20() throws Exception {
            mvc.perform(get("/test/page"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(20))
                    .andExpect(jsonPath("$.totalElements").value(250))
                    .andExpect(jsonPath("$.totalPages").value(13))
                    .andExpect(jsonPath("$.content.length()").value(2));
        }

        @Test
        void capsPageSizeAt100() throws Exception {
            mvc.perform(get("/test/page").param("page", "1").param("size", "500"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page").value(1))
                    .andExpect(jsonPath("$.size").value(100))
                    .andExpect(jsonPath("$.totalPages").value(3));
        }

        @Test
        void acceptsSortOnKnownProperty() throws Exception {
            mvc.perform(get("/test/page").param("sort", "name,desc"))
                    .andExpect(status().isOk());
        }
    }

    enum TestErrorCode implements ErrorCode { STOCK_INSUFFICIENT }

    record CreateItemRequest(@NotBlank String name, @Min(1) int quantity) {
    }

    /** Stands in for an entity when checking sort properties. */
    static class Item {
        String name;
    }

    @RestController
    @RequestMapping("/test")
    static class TestController {

        @GetMapping("/not-found")
        void notFound() {
            throw NotFoundException.of("Equipment", 42);
        }

        @GetMapping("/business-rule")
        void businessRule() {
            throw new BusinessRuleException(TestErrorCode.STOCK_INSUFFICIENT, "Only 2 units available.");
        }

        @GetMapping("/transition")
        void transition() {
            throw new InvalidStateTransitionException("work order", "CLOSED", "start");
        }

        @GetMapping("/stale-client")
        void staleClient() {
            throw new StaleVersionException("Equipment", 42);
        }

        @GetMapping("/optimistic-lock")
        void optimisticLock() {
            throw new ObjectOptimisticLockingFailureException(Item.class, UUID.randomUUID());
        }

        @GetMapping("/integrity")
        void integrity() {
            throw new DataIntegrityViolationException(
                    "duplicate key value violates unique constraint \"uk_equipment_asset_code\"");
        }

        @GetMapping("/unauthenticated")
        void unauthenticated() {
            throw new BadCredentialsException("token expired");
        }

        @GetMapping("/forbidden")
        void forbidden() {
            throw new AccessDeniedException("missing EQUIPMENT_MANAGE");
        }

        @GetMapping("/unexpected")
        void unexpected() {
            throw new IllegalStateException("secret internal detail");
        }

        @PostMapping("/items")
        CreateItemRequest create(@Valid @RequestBody CreateItemRequest request) {
            return request;
        }

        @GetMapping("/items/{id}")
        UUID item(@PathVariable UUID id) {
            return id;
        }

        @GetMapping("/count")
        int count(@RequestParam @Min(1) int count) {
            return count;
        }

        /** Mimics a repository query: resolving an unknown sort property throws PropertyReferenceException. */
        @GetMapping("/page")
        PageResponse<String> page(Pageable pageable) {
            pageable.getSort().forEach(order -> PropertyPath.from(order.getProperty(), Item.class));
            return PageResponse.of(new PageImpl<>(List.of("a", "b"), pageable, 250));
        }
    }
}
