package com.workix.organization;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Maintenance teams of organization A and their members are invisible and unchangeable for organization B. */
@Component
class TeamIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/teams";

    @Override
    public String name() {
        return "Maintenance team";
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
                "POST " + PATH + "/{id}/activate",
                "GET " + PATH + "/{id}/members",
                "POST " + PATH + "/{id}/members",
                "DELETE " + PATH + "/{id}/members/{userId}");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        return "{\"name\":\"Press team %s\",\"description\":\"Night shift\"}".formatted(UUID.randomUUID());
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
                new Write("activate", (id, current) -> post(detailPath(id) + "/activate")),
                new Write("list members", (id, current) -> get(detailPath(id) + "/members")),
                new Write("add a member", (id, current) -> post(detailPath(id) + "/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + UUID.randomUUID() + "\"}")),
                new Write("remove a member", (id, current) ->
                        delete(detailPath(id) + "/members/" + UUID.randomUUID())));
    }
}
