package com.workix.equipment;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Equipment categories of organization A are invisible and unchangeable for organization B. */
@Component
class EquipmentCategoryIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/equipment-categories";

    @Override
    public String name() {
        return "Equipment category";
    }

    @Override
    public Set<String> roles() {
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of("POST " + PATH, "GET " + PATH, "GET " + PATH + "/{id}", "PUT " + PATH + "/{id}",
                "POST " + PATH + "/{id}/deactivate", "POST " + PATH + "/{id}/activate");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        return "{\"name\":\"Category %s\"}".formatted(UUID.randomUUID());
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
                        .content("{\"name\":\"Renamed %s\",\"version\":%s}"
                                .formatted(UUID.randomUUID(), JsonPath.read(current, "$.version").toString()))),
                new Write("deactivate", (id, current) -> post(detailPath(id) + "/deactivate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + JsonPath.read(current, "$.version") + "}")),
                new Write("activate", (id, current) -> post(detailPath(id) + "/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + JsonPath.read(current, "$.version") + "}")));
    }
}
