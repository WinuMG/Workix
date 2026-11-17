package com.workix.organization;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Locations of organization A are invisible and unchangeable for organization B. The tree endpoint is not a paged
 * list, so {@code OrganizationStructureIT} checks it separately.
 */
@Component
class LocationIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/locations";

    @Override
    public String name() {
        return "Location";
    }

    @Override
    public Set<String> roles() {
        return Set.of("SYSTEM_ADMIN");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/tree",
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}",
                "POST " + PATH + "/{id}/deactivate",
                "POST " + PATH + "/{id}/activate");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        return """
                {"type":"SITE","name":"Plant %s","description":"North plant"}""".formatted(UUID.randomUUID());
    }

    @Override
    public String detailPath(String id) {
        return PATH + "/" + id;
    }

    @Override
    public String listPath() {
        return PATH;
    }

    @Override
    public List<Write> writes() {
        return List.of(
                new Write("update", (id, current) -> put(detailPath(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed\",\"version\":" + JsonPath.read(current, "$.version") + "}")),
                new Write("deactivate", (id, current) -> post(detailPath(id) + "/deactivate")),
                new Write("activate", (id, current) -> post(detailPath(id) + "/activate")));
    }
}
