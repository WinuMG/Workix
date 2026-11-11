package com.workix.testsupport.tenant;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The tenant-isolation case for the fixture endpoints ({@link TenantFixtureApi}). Also the template for real
 * modules: copy it next to the module's tests and fill in the module's paths and bodies.
 */
@Component
class TenantFixtureIsolationCase implements TenantIsolationCase {

    @Override
    public String name() {
        return "Fixture record";
    }

    @Override
    public Set<String> roles() {
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + TenantFixtureApi.PATH,
                "GET " + TenantFixtureApi.PATH,
                "GET " + TenantFixtureApi.PATH + "/{id}",
                "PUT " + TenantFixtureApi.PATH + "/{id}",
                "POST " + TenantFixtureApi.PATH + "/{id}/archive",
                "DELETE " + TenantFixtureApi.PATH + "/{id}");
    }

    @Override
    public String createPath() {
        return TenantFixtureApi.PATH;
    }

    @Override
    public String createBody() {
        return "{\"name\":\"Hydraulic press " + UUID.randomUUID() + "\"}";
    }

    @Override
    public String detailPath(String id) {
        return TenantFixtureApi.PATH + "/" + id;
    }

    @Override
    public String listPath() {
        return TenantFixtureApi.PATH;
    }

    @Override
    public List<Write> writes() {
        return List.of(
                new Write("update", (id, current) -> put(detailPath(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed\",\"version\":" + JsonPath.read(current, "$.version") + "}")),
                new Write("archive", (id, current) -> post(detailPath(id) + "/archive")),
                new Write("delete", (id, current) -> delete(detailPath(id))));
    }
}
