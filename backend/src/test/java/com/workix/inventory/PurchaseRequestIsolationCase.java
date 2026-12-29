package com.workix.inventory;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Purchase requests of organization A are invisible and unchangeable for organization B, at every step. */
@Component
class PurchaseRequestIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/purchase-requests";

    @Override
    public String name() {
        return "Purchase requests";
    }

    @Override
    public Set<String> roles() {
        // The inventory manager writes, orders and receives; the factory manager decides.
        return Set.of("INVENTORY_MANAGER", "FACTORY_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}",
                "POST " + PATH + "/{id}/submit",
                "POST " + PATH + "/{id}/approve",
                "POST " + PATH + "/{id}/reject",
                "POST " + PATH + "/{id}/cancel",
                "POST " + PATH + "/{id}/order",
                "POST " + PATH + "/{id}/receipts",
                "POST " + PATH + "/{id}/close");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String partId = prerequisites.create("/api/v1/parts", """
                {"partNumber":"ISO-PR-%s","name":"Isolation belt","unit":"EA"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8)));
        return "{\"lines\":[{\"partId\":\"%s\",\"quantity\":2}]}".formatted(partId);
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
                                {"reason":"Taken over","lines":[{"partId":"%s","quantity":9}],"version":%s}"""
                                .formatted(JsonPath.<String>read(current, "$.lines[0].part.id"), version(current)))),
                step("submit", ""),
                step("approve", ""),
                step("reject", ",\"reason\":\"No\""),
                step("cancel", ""),
                step("order", ",\"supplierId\":\"%s\"".formatted(UUID.randomUUID())),
                new Write("receipts", (id, current) -> post(detailPath(id) + "/receipts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version":%s,"lines":[{"lineId":"%s","quantity":1,"unitCost":1}]}"""
                                .formatted(version(current), JsonPath.<String>read(current, "$.lines[0].id")))),
                step("close", ",\"reason\":\"Done\""));
    }

    private Write step(String action, String fields) {
        return new Write(action, (id, current) -> post(detailPath(id) + "/" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%s%s}".formatted(version(current), fields)));
    }

    private static String version(String current) {
        return JsonPath.read(current, "$.version").toString();
    }
}
