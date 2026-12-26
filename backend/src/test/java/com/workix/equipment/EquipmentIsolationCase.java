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

/** Equipment of organization A is invisible and unchangeable for organization B. */
@Component
class EquipmentIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/equipment";

    @Override
    public String name() {
        return "Equipment";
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
                "POST " + PATH + "/{id}/retire",
                "POST " + PATH + "/{id}/status");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        return """
                {"assetCode":"ISO-%s","name":"Isolation press","criticality":"HIGH","downtimeCostPerHour":800}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8));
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
                new Write("change status", (id, current) -> post(detailPath(id) + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"STOPPED\",\"reason\":\"Jam\",\"version\":"
                                + JsonPath.read(current, "$.version") + "}")),
                new Write("update", (id, current) -> put(detailPath(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assetCode":"%s","name":"Renamed","criticality":"LOW","version":%s}"""
                                .formatted(JsonPath.read(current, "$.assetCode"),
                                        JsonPath.read(current, "$.version").toString()))),
                new Write("retire", (id, current) -> post(detailPath(id) + "/retire")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Taken over\",\"version\":" + JsonPath.read(current, "$.version") + "}")));
    }
}
