package com.workix.identity;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Users of organization A are invisible and unchangeable for organization B. */
@Component
class UserIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/users";

    @Override
    public String name() {
        return "User";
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
                {"email":"isolated-%s@example.com","fullName":"Isolated Person","password":"Correct-Horse-9",\
                "roleIds":[]}""".formatted(UUID.randomUUID());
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
                                {"email":"renamed-%s@example.com","fullName":"Renamed","roleIds":[],"version":%s}"""
                                .formatted(UUID.randomUUID(), JsonPath.read(current, "$.version").toString()))),
                new Write("deactivate", (id, current) -> post(detailPath(id) + "/deactivate")),
                new Write("activate", (id, current) -> post(detailPath(id) + "/activate")));
    }
}
