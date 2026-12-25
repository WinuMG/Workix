package com.workix.priority;

import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The priority of organization A's work orders (US-07.2) can neither be read nor overridden by organization B. The
 * record is a work order; its priority breakdown is the detail.
 */
@Component
class PriorityIsolationCase implements TenantIsolationCase {

    private static final String WORK_ORDERS = "/api/v1/work-orders";

    @Override
    public String name() {
        return "Work order priority";
    }

    @Override
    public Set<String> roles() {
        // Creates the equipment and the order, reads the breakdown and overrides.
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "GET " + WORK_ORDERS + "/{id}/priority",
                "PUT " + WORK_ORDERS + "/{id}/priority-override",
                "DELETE " + WORK_ORDERS + "/{id}/priority-override");
    }

    @Override
    public String createPath() {
        return WORK_ORDERS;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-PRI-%s","name":"Isolation conveyor","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8)));
        return """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Isolation belt","priority":"MEDIUM"}"""
                .formatted(equipmentId);
    }

    @Override
    public String detailPath(String id) {
        return WORK_ORDERS + "/" + id + "/priority";
    }

    @Override
    public String listPath() {
        return WORK_ORDERS;
    }

    @Override
    public List<Write> writes() {
        return List.of(
                new Write("override", (id, current) -> put(WORK_ORDERS + "/" + id + "/priority-override")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priority\":\"CRITICAL\",\"reason\":\"Taken over\",\"version\":0}")),
                new Write("remove override", (id, current) -> delete(WORK_ORDERS + "/" + id + "/priority-override")
                        .queryParam("version", "0")));
    }
}
