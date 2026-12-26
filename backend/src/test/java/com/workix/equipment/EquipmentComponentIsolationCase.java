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

/** Components of organization A's equipment are invisible and unchangeable for organization B (US-04.4). */
@Component
class EquipmentComponentIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/equipment-components";

    @Override
    public String name() {
        return "Equipment component";
    }

    @Override
    public Set<String> roles() {
        return Set.of("MAINTENANCE_MANAGER");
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
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-CMP-%s","name":"Isolation press","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8)));
        return "{\"equipmentId\":\"%s\",\"name\":\"Main pump\"}".formatted(equipmentId);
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
                        .content("{\"name\":\"Renamed\",\"version\":%s}"
                                .formatted(JsonPath.read(current, "$.version").toString()))),
                new Write("deactivate", (id, current) -> post(detailPath(id) + "/deactivate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + JsonPath.read(current, "$.version") + "}")),
                new Write("activate", (id, current) -> post(detailPath(id) + "/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + JsonPath.read(current, "$.version") + "}")));
    }
}
