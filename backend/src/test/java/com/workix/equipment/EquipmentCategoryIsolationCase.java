package com.workix.equipment;

import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Equipment categories of organization A are invisible to organization B. Editing them comes with US-04.4. */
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
        return Set.of("POST " + PATH, "GET " + PATH, "GET " + PATH + "/{id}");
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
        return List.of();
    }
}
