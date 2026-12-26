package com.workix.equipment;

import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The history of organization A's equipment does not exist for organization B. That the entries themselves stay in
 * their organization is checked in {@code EquipmentHistoryIT}.
 */
@Component
class EquipmentHistoryIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/equipment";

    @Override
    public String name() {
        return "Equipment history";
    }

    @Override
    public Set<String> roles() {
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of("GET " + PATH + "/{id}/history");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        return """
                {"assetCode":"ISO-H-%s","name":"Isolation press","criticality":"HIGH"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8));
    }

    @Override
    public String detailPath(String id) {
        return PATH + "/" + id + "/history";
    }

    @Override
    public String listPath() {
        return PATH;
    }

    @Override
    public List<Write> writes() {
        return List.of();
    }
}
