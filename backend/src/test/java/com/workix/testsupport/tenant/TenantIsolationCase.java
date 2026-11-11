package com.workix.testsupport.tenant;

import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Set;

/**
 * Describes one organization-owned resource for {@link TenantIsolationSuite} (US-02.3, sub-task 02.3.2). Every
 * module adds one per resource as a {@code @Component} in its test sources; {@code TenantIsolationIT} finds it by
 * component scanning and runs the suite on it. {@code TenantIsolationIT} also fails while any {@code /api/**}
 * endpoint is not listed in some case's {@link #coveredEndpoints()} (or exempted there with a reason).
 * <p>
 * Paths are full request paths, for example {@code "/api/v1/equipment/" + id}. Bodies are JSON.
 */
public interface TenantIsolationCase {

    /** Shown as the test name, for example {@code "Equipment"}. */
    String name();

    /** Roles both test users get; they need every permission the endpoints require, so a 403 cannot hide a leak. */
    Set<String> roles();

    /**
     * The endpoints this case covers, as {@code "METHOD /pattern"} exactly as Spring maps them, for example
     * {@code "GET /api/v1/equipment/{id}"}.
     */
    Set<String> coveredEndpoints();

    /** The POST path that creates one record. The response body must contain the new record's {@code id}. */
    String createPath();

    /** A valid JSON object body for {@link #createPath()}. Must be unique per call if names must be unique. */
    String createBody();

    /** GET path of one record. */
    String detailPath(String id);

    /**
     * GET path of the list. The response must be a {@code PageResponse} ({@code content[].id}, {@code totalElements}).
     */
    String listPath();

    /** Every request that changes or deletes one record (update, lifecycle actions, delete). */
    List<Write> writes();

    /**
     * One changing request.
     *
     * @param name    shown in failure messages, for example {@code "update"}
     * @param request builds the request for a record id; {@code current} is the record's detail JSON as its owner
     *                sees it (for the version and other required fields)
     */
    record Write(String name, WriteRequest request) {
    }

    @FunctionalInterface
    interface WriteRequest {
        MockHttpServletRequestBuilder build(String id, String current);
    }
}
