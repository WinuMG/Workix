package com.workix.shared.web;

/**
 * Versioned base paths for the REST API. Every controller maps under one of these, for example
 * {@code @RequestMapping(ApiPaths.V1 + "/equipment")}. Breaking changes go into a new version; adding
 * fields is not a breaking change.
 */
public final class ApiPaths {

    public static final String V1 = "/api/v1";

    private ApiPaths() {
    }
}
