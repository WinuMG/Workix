package com.workix.inventory;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Spare parts and their stock movements of organization A are invisible and unchangeable for organization B. */
@Component
class SparePartIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/parts";

    @Override
    public String name() {
        return "Spare parts";
    }

    @Override
    public Set<String> roles() {
        return Set.of("INVENTORY_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}",
                "GET " + PATH + "/{id}/movements",
                "POST " + PATH + "/{id}/receipts",
                "POST " + PATH + "/{id}/adjustments");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        // Part numbers are unique per organization, so each call gets its own.
        return """
                {"partNumber":"ISO-%s","name":"Isolation bearing","unit":"EA","openingQuantity":4,\
                "openingUnitCost":2.5}""".formatted(UUID.randomUUID().toString().substring(0, 8));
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
                        .content("""
                                {"partNumber":"%s","name":"Renamed","unit":"EA","active":true,"version":%s}"""
                                .formatted(JsonPath.read(current, "$.partNumber"),
                                        JsonPath.read(current, "$.version").toString()))),
                new Write("receive", (id, current) -> post(detailPath(id) + "/receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":10,\"unitCost\":1}")),
                new Write("adjust", (id, current) -> post(detailPath(id) + "/adjustments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"change\":-4,\"reason\":\"LOST\"}")),
                // Not a change, but the history of a record: B must not see it either.
                new Write("movements", (id, current) -> get(detailPath(id) + "/movements")));
    }
}
