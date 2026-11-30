package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Breakdown reports of organization A are invisible and unchangeable for organization B. */
@Component
class FailureReportIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/failures";

    @Override
    public String name() {
        return "Breakdown reports";
    }

    @Override
    public Set<String> roles() {
        // Creates the equipment, reports, reads and assesses.
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}/assessment");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-FR-%s","name":"Isolation mixer","criticality":"MEDIUM"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8)));
        return """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:00:00Z","symptoms":"Isolation mixer jammed",\
                "equipmentStopped":false,"category":"MECHANICAL","severity":2,"productionImpact":2,"safetyRisk":1}"""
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
        return List.of(new Write("assessment", (id, current) -> put(detailPath(id) + "/assessment")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"severity\":5,\"productionImpact\":5,\"safetyRisk\":5,\"version\":%s}"
                        .formatted(JsonPath.read(current, "$.version").toString()))));
    }
}
