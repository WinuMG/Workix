package com.workix.inventory;

import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Parts on work orders of organization A are invisible and unchangeable for organization B. */
@Component
class WorkOrderPartIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/work-order-parts";

    @Override
    public String name() {
        return "Work order parts";
    }

    @Override
    public Set<String> roles() {
        // The maintenance manager creates the order and changes its parts; the inventory manager creates the part.
        return Set.of("MAINTENANCE_MANAGER", "INVENTORY_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "POST " + PATH + "/{id}/reserve",
                "POST " + PATH + "/{id}/issue",
                "POST " + PATH + "/{id}/return",
                "POST " + PATH + "/{id}/release",
                "DELETE " + PATH + "/{id}");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-WP-%s","name":"Isolation pump","criticality":"MEDIUM"}""".formatted(unique));
        String partId = prerequisites.create("/api/v1/parts", """
                {"partNumber":"ISO-WP-%s","name":"Isolation seal","unit":"EA","openingQuantity":5,\
                "openingUnitCost":1}""".formatted(unique));
        String workOrderId = prerequisites.create("/api/v1/work-orders", """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Isolation repair","priority":"LOW"}"""
                .formatted(equipmentId));
        return """
                {"workOrderId":"%s","partId":"%s","quantity":2,"reserve":true}""".formatted(workOrderId, partId);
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
                quantity("reserve"),
                quantity("issue"),
                quantity("return"),
                quantity("release"),
                new Write("remove", (id, current) -> delete(detailPath(id))));
    }

    private Write quantity(String action) {
        return new Write(action, (id, current) -> post(detailPath(id) + "/" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":1}"));
    }
}
