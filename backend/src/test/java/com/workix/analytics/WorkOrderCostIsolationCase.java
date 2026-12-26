package com.workix.analytics;

import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** What a work order of organization A cost is invisible for organization B. */
@Component
class WorkOrderCostIsolationCase implements TenantIsolationCase {

    private static final String WORK_ORDERS = "/api/v1/work-orders";
    private static final String PATH = "/api/v1/analytics/maintenance-cost/work-orders";

    @Override
    public String name() {
        return "Work order cost";
    }

    @Override
    public Set<String> roles() {
        // Creates the equipment and the order, and reads reports.
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of("GET " + PATH + "/{id}");
    }

    @Override
    public String createPath() {
        return WORK_ORDERS;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-AC-%s","name":"Isolation fan","criticality":"LOW"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8)));
        return """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Isolation fan repair","priority":"LOW"}"""
                .formatted(equipmentId);
    }

    @Override
    public String detailPath(String id) {
        return PATH + "/" + id;
    }

    /** Costs have no list of their own; the orders they belong to do. */
    @Override
    public String listPath() {
        return WORK_ORDERS;
    }

    @Override
    public List<Write> writes() {
        return List.of();
    }
}
