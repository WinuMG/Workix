package com.workix.identity;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Roles of organization A are invisible and unchangeable for organization B. */
@Component
class RoleIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/roles";

    @Override
    public String name() {
        return "Role";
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
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}",
                "DELETE " + PATH + "/{id}");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        return """
                {"name":"Isolated role %s","description":"Reads equipment","permissions":["EQUIPMENT_READ"]}"""
                .formatted(UUID.randomUUID());
    }

    @Override
    public String detailPath(String id) {
        return PATH + "/" + id;
    }

    @Override
    public String listPath() {
        return PATH + "?size=100";
    }

    @Override
    public List<Write> writes() {
        return List.of(
                new Write("update", (id, current) -> put(detailPath(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Renamed %s","description":"","permissions":["ROLE_MANAGE"],"version":%s}"""
                                .formatted(UUID.randomUUID(), JsonPath.read(current, "$.version").toString()))),
                new Write("delete", (id, current) -> delete(detailPath(id))));
    }
}
