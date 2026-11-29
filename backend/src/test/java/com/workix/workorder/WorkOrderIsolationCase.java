package com.workix.workorder;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Work orders of organization A are invisible and unchangeable for organization B. */
@Component
class WorkOrderIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/work-orders";

    @Override
    public String name() {
        return "Work orders";
    }

    @Override
    public Set<String> roles() {
        // Creates the equipment the order is for, and the order.
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}",
                "POST " + PATH + "/{id}/assign");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-WO-%s","name":"Isolation pump","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8)));
        return """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Isolation repair","priority":"HIGH",\
                "maintenanceInstructions":"Lock out the isolation pump first","tasks":["Isolation check"]}"""
                .formatted(equipmentId);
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
                                {"title":"Taken over","priority":"LOW","version":%s}"""
                                .formatted(JsonPath.read(current, "$.version").toString()))),
                new Write("assign", (id, current) -> post(detailPath(id) + "/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"leadTechnicianId":"%s","version":%s}"""
                                .formatted(UUID.randomUUID(), JsonPath.read(current, "$.version").toString()))));
    }
}
